// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.List;

/**
 * Sidecar store round-trip, corruption handling and bounds. The store is
 * data, never code: a corrupt store means "unsigned", never an error.
 */
public final class CodeSignoffStoreTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static List<String> lines() {
        return List.of(
                "int init(void) {",
                "    spi_init(3, 8000000);",
                "    spi_transfer(buf, 2);",
                "    return 0;",
                "}");
    }

    private static CodeSignoffStore sample() {
        var store = new CodeSignoffStore();
        var a = CodeSignoff.empty();
        a.sign(2, 3, lines(), "niwantha", "What happens if spi_transfer fails here?",
                "It retries twice,\tthen reports -EIO.\nThat is the driver contract.");
        store.put("src/a.c", a);
        var b = CodeSignoff.empty();
        b.sign(1, 1, lines(), "niwantha", "In one line, what does this code do?",
                "It opens the function.");
        store.put("src/b.c", b);
        return store;
    }

    public static void main(String[] args) {
        var store = sample();
        String text = store.serialize();
        check(text.startsWith("zew-signoff 1\n"), "the sidecar starts with its version header");

        // A question and answer with a tab and a newline survive the round trip.
        var roundTrip = CodeSignoffStore.parse(text);
        CodeSignoff a = roundTrip.store().forFile("src/a.c");
        check(a.isSigned(2, 3, lines())
                        && a.recordFor(2, 3).signer().equals("niwantha")
                        && a.recordFor(2, 3).question()
                                .equals("What happens if spi_transfer fails here?")
                        && a.recordFor(2, 3).answer().equals(
                                "It retries twice,\tthen reports -EIO.\nThat is the driver contract.")
                        && roundTrip.store().forFile("src/b.c").isSigned(1, 1, lines())
                        && roundTrip.store().forFile("src/missing.c").isEmpty()
                        && roundTrip.skippedLines() == 0,
                "a round trip keeps every record, signer, question and answer");

        // A single line is written without a dash.
        String hash = CodeSignoff.contentHash(lines(), 1, 1);
        var single = CodeSignoffStore.parse("zew-signoff 1\nsrc/a.c\t1\t" + hash
                + "\tniwantha\t1796550000000\tWhat does this do?\tIt opens.\n");
        check(single.store().forFile("src/a.c").isSigned(1, 1, lines())
                        && single.skippedLines() == 0,
                "a span without a dash means one line");

        // A corrupt header means an empty store, never an error.
        check(CodeSignoffStore.parse("zew-signoff 2\nsrc/a.c\t1\t" + hash
                                + "\tniwantha\t1796550000000\tQ?\tA.\n").store().isEmpty()
                        && CodeSignoffStore.parse("not a sidecar").store().isEmpty()
                        && CodeSignoffStore.parse(null).store().isEmpty()
                        && CodeSignoffStore.parse("").store().isEmpty(),
                "a missing or corrupt header yields an empty store");

        // Bad lines are skipped and counted; good lines still load.
        String mixed = "zew-signoff 1\n"
                + "src/a.c\t1\t" + hash + "\tniwantha\t1796550000000\tWhat does this do?\tIt opens.\n"
                + "src/a.c\t2\tNOTAHASH\tniwantha\t1796550000000\tQ?\tA.\n"
                + "src/a.c\tbad-span\t" + hash + "\tniwantha\t1796550000000\tQ?\tA.\n"
                + "../escape.c\t1\t" + hash + "\tniwantha\t1796550000000\tQ?\tA.\n"
                + "src/a.c\t1\t" + hash + "\t\t1796550000000\tQ?\tA.\n"
                + "src/a.c\t1\t" + hash + "\tniwantha\t1796550000000\tQ?\t\n"
                + "src/a.c\t1\t" + hash + "\tniwantha\t1796550000000\tQ?\\\tA.\n"
                + "src/a.c\t1\t" + hash + "\tniwantha\t1796550000000\n"
                + "src/a.c\t1\t" + hash + "\tniwantha\tnot-a-time\tQ?\tA.\n";
        var parsed = CodeSignoffStore.parse(mixed);
        check(parsed.store().forFile("src/a.c").isSigned(1, 1, lines())
                        && parsed.skippedLines() == 8,
                "bad lines are skipped and counted while good lines still load");

        // Escaping round-trips backslash, tab, newline and carriage return.
        String tricky = "back\\slash\ttab\nnewline\rcarriage";
        check(CodeSignoffStore.unescape(CodeSignoffStore.escape(tricky)).equals(tricky)
                        && CodeSignoffStore.unescape("bad\\xescape") == null
                        && CodeSignoffStore.unescape("trailing\\") == null,
                "escaping round-trips and malformed escapes are rejected");

        // A store over the byte cap parses as empty.
        String huge = "zew-signoff 1\n" + "x".repeat(CodeSignoffStore.MAX_BYTES);
        check(CodeSignoffStore.parse(huge).store().isEmpty(),
                "text over the byte cap parses as an empty store");

        // A store stops taking files past the file cap.
        var manyFiles = new StringBuilder("zew-signoff 1\n");
        for (int i = 0; i < CodeSignoffStore.MAX_FILES + 5; i++) {
            manyFiles.append("src/f").append(i).append(".c\t1\t").append(hash)
                    .append("\tniwantha\t1796550000000\tQ?\tA.\n");
        }
        var capped = CodeSignoffStore.parse(manyFiles.toString());
        check(capped.store().files().size() == CodeSignoffStore.MAX_FILES
                        && capped.skippedLines() == 5,
                "files past the file cap are dropped and counted");

        // Records past the per-file cap are dropped and counted.
        var manyRecords = new StringBuilder("zew-signoff 1\n");
        for (int i = 1; i <= CodeSignoff.MAX_RECORDS_PER_FILE + 3; i++) {
            manyRecords.append("src/a.c\t").append(i).append("\t").append(hash)
                    .append("\tniwantha\t1796550000000\tQ?\tA.\n");
        }
        var cappedRecords = CodeSignoffStore.parse(manyRecords.toString());
        check(cappedRecords.store().forFile("src/a.c").records().size()
                                == CodeSignoff.MAX_RECORDS_PER_FILE
                        && cappedRecords.skippedLines() == 3,
                "records past the per-file cap are dropped and counted");

        // Putting an empty sign-off removes the file; the store empties.
        var shrinking = sample();
        shrinking.put("src/a.c", CodeSignoff.empty());
        check(!shrinking.files().containsKey("src/a.c")
                        && shrinking.files().containsKey("src/b.c"),
                "putting an empty sign-off removes the file from the store");
        shrinking.put("src/b.c", CodeSignoff.empty());
        check(shrinking.isEmpty() && shrinking.serialize().equals("zew-signoff 1\n"),
                "an empty store serialises to just its header");

        System.out.println("CodeSignoffStoreTests: " + checks + " checks passed");
    }
}
