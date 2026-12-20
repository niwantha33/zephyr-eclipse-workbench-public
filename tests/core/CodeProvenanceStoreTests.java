// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;

/**
 * Sidecar store round-trip, corruption handling and bounds. The store is
 * data, never code: a corrupt store means "unknown origin", never an error.
 */
public final class CodeProvenanceStoreTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static CodeProvenanceStore sample() {
        var store = new CodeProvenanceStore();
        var a = CodeProvenance.empty();
        a.recordTyped(1, 3);
        a.recordAiAccepted(5, 7, "chatgpt");
        store.put("src/a.c", a);
        var b = CodeProvenance.empty();
        b.recordPasted(2, 2);
        store.put("src/b.c", b);
        return store;
    }

    public static void main(String[] args) {
        var store = sample();
        String text = store.serialize();
        check(text.startsWith("zew-provenance 1\n"), "the sidecar starts with its version header");
        check(!text.contains("UNKNOWN"), "unknown lines are not stored at all");

        var roundTrip = CodeProvenanceStore.parse(text);
        check(roundTrip.store().forFile("src/a.c").originAt(2) == CodeOrigin.TYPED
                        && roundTrip.store().forFile("src/a.c").originAt(6) == CodeOrigin.AI_ACCEPTED
                        && roundTrip.store().forFile("src/a.c").sourceAt(6).equals("chatgpt")
                        && roundTrip.store().forFile("src/a.c").originAt(4) == CodeOrigin.UNKNOWN
                        && roundTrip.store().forFile("src/b.c").originAt(2) == CodeOrigin.PASTED
                        && roundTrip.store().forFile("src/missing.c").isEmpty()
                        && roundTrip.skippedLines() == 0,
                "a round trip keeps every range, source and unknown line");

        // A single line is written without a dash.
        var single = CodeProvenanceStore.parse("zew-provenance 1\nsrc/a.c\t22\tTYPED\n");
        check(single.store().forFile("src/a.c").originAt(22) == CodeOrigin.TYPED
                        && single.store().forFile("src/a.c").originAt(21) == CodeOrigin.UNKNOWN,
                "a span without a dash means one line");

        // Names are stored case-insensitively; a source is kept only for AI lines.
        var named = CodeProvenanceStore.parse("zew-provenance 1\n"
                + "src/a.c\t1\tai_accepted\tbob\n"
                + "src/a.c\t2\tTYPED\tbob\n");
        check(named.store().forFile("src/a.c").originAt(1) == CodeOrigin.AI_ACCEPTED
                        && named.store().forFile("src/a.c").sourceAt(1).equals("bob")
                        && named.store().forFile("src/a.c").sourceAt(2).isEmpty(),
                "origin names parse case-insensitively, sources stay with AI lines");

        // A bad header means the whole store is empty — never an error.
        var badHeader = CodeProvenanceStore.parse("garbage\nsrc/a.c\t1\tTYPED\n");
        check(badHeader.store().isEmpty(), "a corrupt header yields an empty store");
        var emptyText = CodeProvenanceStore.parse("");
        check(emptyText.store().isEmpty(), "empty text yields an empty store");
        check(CodeProvenanceStore.parse(null).store().isEmpty(),
                "null text yields an empty store");

        // Bad lines are skipped and counted; good lines survive.
        var corrupt = CodeProvenanceStore.parse("zew-provenance 1\n"
                + "src/a.c\t1-3\tTYPED\n"
                + "badline\n"
                + "src/a.c\txx\tTYPED\n"
                + "src/a.c\t0\tTYPED\n"
                + "src/a.c\t1-2\tNOPE\n"
                + "src/../etc/passwd\t1\tTYPED\n"
                + "/abs/path.c\t1\tTYPED\n"
                + "src\\win.c\t1\tTYPED\n"
                + "src/a.c\t9\tPASTED\n");
        check(corrupt.skippedLines() == 7,
                "seven bad lines skipped, got " + corrupt.skippedLines());
        check(corrupt.store().forFile("src/a.c").originAt(2) == CodeOrigin.TYPED
                        && corrupt.store().forFile("src/a.c").originAt(9) == CodeOrigin.PASTED
                        && corrupt.store().forFile("src/../etc/passwd").isEmpty(),
                "good lines survive corruption; traversal paths are rejected");

        // Bounds: oversized text is dropped whole; file count is capped.
        var tooBig = CodeProvenanceStore.parse("x".repeat(CodeProvenanceStore.MAX_BYTES + 1));
        check(tooBig.store().isEmpty(), "an oversized sidecar is dropped whole");
        var manyFiles = new CodeProvenanceStore();
        for (int i = 0; i < 150; i++) {
            var file = CodeProvenance.empty();
            file.recordTyped(1, 1);
            manyFiles.put("src/f" + i + ".c", file);
        }
        check(manyFiles.files().size() == CodeProvenanceStore.MAX_FILES,
                "files stop at the per-project cap, got " + manyFiles.files().size());
        var huge = CodeProvenanceStore.parse(manyFiles.serialize());
        check(huge.store().files().size() == CodeProvenanceStore.MAX_FILES,
                "a stored file at the cap parses back at the cap");

        // Putting an empty provenance removes the file; the map is a copy.
        var mutable = sample();
        mutable.put("src/a.c", CodeProvenance.empty());
        check(!mutable.files().containsKey("src/a.c"), "empty provenance removes the file");
        check(mutable.files().size() == 1, "removing leaves only the other file");
        try {
            mutable.files().put("src/fake.c", CodeProvenance.empty());
            check(false, "the files map must be a copy, not a live view");
        } catch (UnsupportedOperationException expected) {
            checks++;
        }

        // Serializing an empty store writes only the header.
        check(new CodeProvenanceStore().serialize().equals("zew-provenance 1\n"),
                "an empty store serializes to the header alone");

        System.out.println("CodeProvenanceStoreTests PASS: " + checks + " checks");
    }
}
