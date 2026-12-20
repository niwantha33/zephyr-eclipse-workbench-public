// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.AiIntegerModel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

public final class AiIntegerModelTests {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("AI model regression");
    }

    private static void rejected(byte[] bytes) throws Exception {
        try {
            AiIntegerModel.parse(bytes);
            throw new AssertionError("Invalid model accepted");
        } catch (IllegalArgumentException | java.io.IOException expected) { }
    }

    private static void rejected(String text) throws Exception {
        rejected(text.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        Path sample = Path.of("firmware/ai/cpu_demo/synthetic.zewai");
        byte[] raw = Files.readAllBytes(sample);
        String text = new String(raw, StandardCharsets.UTF_8);
        AiIntegerModel model = AiIntegerModel.load(sample);
        check(model.inputs() == 4 && model.hidden() == 6 && model.outputs() == 3);
        check(model.parameterBytes() == 78 && model.macTerms() == 42);
        check(model.sha256().equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw))));
        int[][] input = {{0,0,0,0}, {12,14,30,20}, {50,50,20,10},
                         {60,65,100,10}, {60,65,30,100}, {127,127,127,127}};
        int[][] want = {{9,1,-10}, {3,1,-4}, {-24,19,5}, {-37,-25,62},
                        {-37,-67,104}, {-96,-140,236}};
        int[] labels = {0,0,1,2,2,2};
        for (int i = 0; i < input.length; i++) {
            var result = model.infer(input[i]);
            check(result.index() == labels[i] && Arrays.equals(result.scores(), want[i]));
            int[] changed = result.scores();
            changed[0] = 999;
            check(Arrays.equals(result.scores(), want[i]));
        }
        rejected(new byte[AiIntegerModel.MAX_BYTES + 1]);
        rejected(new byte[] {(byte) 0xff});
        rejected(text.replace("ZEW-AI-1", "ZEW-AI-2"));
        rejected(text.replace("shape=4,6,3", "shape=17,6,3"));
        rejected(text.replace("labels=idle,normal,anomaly", "labels=idle,idle,anomaly"));
        rejected(text.replace("labels=idle,normal,anomaly", "labels=idle,normal,a\"b"));
        rejected(text.replace("b2=0,1,-1", "b2=0,1,1000001"));
        rejected(text.replace("w1=-1", "w1=-129"));
        rejected(text.replace("b2=0,1,-1", "b2=0,1"));
        rejected(text + "extra=1\n");
        for (String invalid : new String[] {"0,0", "0,0,0,128", "0,0,0,-1", "0,0,0,1.0"}) {
            try { model.infer(invalid); throw new AssertionError("Invalid input accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        AiIntegerModel tiny = AiIntegerModel.parse(
                "ZEW-AI-1\nshape=1,1,2\nlabels=a,b\nw1=1\nb1=0\nw2=0,0\nb2=0,0\n"
                .getBytes(StandardCharsets.UTF_8));
        check(tiny.infer("127").index() == 0 && tiny.parameterBytes() == 15);
        Path directory = Files.createTempDirectory("zew-ai-model-test");
        Path header = directory.resolve("model.h");
        try {
            model.exportHeader(header);
            check(Files.readString(header).equals(model.header()));
            check(model.header().contains(model.sha256()));
            try { model.exportHeader(header); throw new AssertionError("Overwrite accepted"); }
            catch (java.nio.file.FileAlreadyExistsException expected) { }
        } finally {
            Files.deleteIfExists(header);
            Files.delete(directory);
        }
        if (args.length == 1) model.exportHeader(Path.of(args[0]));
        else if (args.length == 2 && args[0].equals("--tiny")) tiny.exportHeader(Path.of(args[1]));
        else if (args.length != 0) throw new IllegalArgumentException("Unexpected test arguments");
        System.out.println("AI integer model import, inference, bounds and export checks passed.");
    }
}
