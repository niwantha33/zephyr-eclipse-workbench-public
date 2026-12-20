// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.AiIntegerModel;
import io.github.niwantha33.zew.core.AiZephyrProject;
import io.github.niwantha33.zew.core.AiSignalPipeline;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class AiZephyrProjectTests {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("AI project generation regression");
    }

    public static void main(String[] args) throws Exception {
        var model = AiIntegerModel.load(Path.of("firmware/ai/cpu_demo/synthetic.zewai"));
        Path temp = Files.createTempDirectory("zew-ai-app-tests").toRealPath();
        try {
            Path app = temp.resolve("app");
            try {
                AiZephyrProject.generate(model, app, "0,0,0,128");
                throw new AssertionError("Invalid input accepted");
            } catch (IllegalArgumentException expected) {
                check(!Files.exists(app));
            }
            AiZephyrProject.generate(model, app, "60,65,100,10");
            check(Files.readString(app.resolve("src/zew_ai_model.h")).equals(model.header()));
            String main = Files.readString(app.resolve("src/main.c"));
            check(main.contains("{{60, 65, 100, 10}, {-37, -25, 62}, 2}"));
            check(main.contains("AI_RESULT"));
            check(Files.readString(app.resolve("CMakeLists.txt")).contains("target_sources(app PRIVATE src/main.c)"));
            check(Files.readString(app.resolve("prj.conf")).contains("CONFIG_PRINTK=y"));
            check(Files.readString(app.resolve("zew-ai-generation.txt")).contains("status=GENERATED_ONLY"));
            check(Files.readString(app.resolve("zew-ai-generation.txt")).contains(model.sha256()));
            try {
                AiZephyrProject.generate(model, app, "0,0,0,0");
                throw new AssertionError("Overwrite accepted");
            } catch (java.nio.file.FileAlreadyExistsException expected) {
                check(Files.readString(app.resolve("src/main.c")).equals(main));
            }
            Path processed= temp.resolve("processed");
            var config=new AiSignalPipeline.Config(4,150,-10,3);
            AiZephyrProject.generate(model,processed,"60,65,100,10",config);
            check(Files.readString(processed.resolve("src/zew_ai_preprocess.h")).equals(config.header()));
            check(Files.readString(processed.resolve("preprocessing.txt")).equals(config.recipe()));
            check(Files.readString(processed.resolve("src/main.c")).contains("zew_pre_apply"));
            if (args.length == 2 && args[0].equals("--preprocess"))
                AiZephyrProject.generate(model,Path.of(args[1]).toAbsolutePath(),"60,65,100,10",config);
            else if (args.length == 1)
                AiZephyrProject.generate(model, Path.of(args[0]).toAbsolutePath(), "60,65,100,10");
            else if (args.length != 0) throw new IllegalArgumentException("Unexpected test argument");
        } finally {
            try (var files = Files.walk(temp)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("Generated application identity, known answers, invalid input and no-overwrite checks passed.");
    }
}
