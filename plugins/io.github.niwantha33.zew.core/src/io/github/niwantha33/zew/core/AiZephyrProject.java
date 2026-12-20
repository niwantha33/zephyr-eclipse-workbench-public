// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Generates an independent, known-answer Zephyr application; never builds or flashes. */
public final class AiZephyrProject {
    private AiZephyrProject() {}

    public static void generate(AiIntegerModel model, Path destination, String input) throws IOException {
        generate(model,destination,input,null);
    }
    public static void generate(AiIntegerModel model, Path destination, String input,
                                AiSignalPipeline.Config preprocessing) throws IOException {
        if (model == null || destination == null || !destination.isAbsolute())
            throw new IllegalArgumentException("Select an absolute new application directory.");
        Path root = destination.normalize();
        if (!root.equals(destination) || root.getParent() == null
                || !Files.isDirectory(root.getParent(), LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Select a new child of an existing directory.");
        Path parent = root.getParent();
        for (Path p = parent; p != null; p = p.getParent()) {
            if (Files.isSymbolicLink(p)) throw new IllegalArgumentException("Linked output parent refused.");
        }
        // Validate everything before mutating the destination.
        model.infer(input);
        int[] custom = java.util.Arrays.stream(input.split(",", -1)).mapToInt(Integer::parseInt).toArray();
        int[][] vectors = {new int[model.inputs()], new int[model.inputs()], custom};
        java.util.Arrays.fill(vectors[1], 127);
        if(preprocessing!=null&&preprocessing.inputs()!=model.inputs())
            throw new IllegalArgumentException("Preprocessing and model shape differ.");
        var pipeline=preprocessing==null?null:new AiSignalPipeline.State(preprocessing);
        StringBuilder rows = new StringBuilder();
        for (int[] vector : vectors) {
            int[] features=pipeline==null?vector:pipeline.apply(vector);
            var result = model.infer(features);
            rows.append("    {").append(array(vector)).append(", ").append(array(result.scores()))
                    .append(", ").append(result.index());
            if(pipeline!=null)rows.append(", ").append(array(features));
            rows.append("},\n");
        }
        String source = """
                /* SPDX-License-Identifier: Apache-2.0 */
                #include <zephyr/kernel.h>
                #include <zephyr/sys/printk.h>
                #include <stdint.h>
                #include <stdbool.h>
                #include "zew_ai_model.h"

                struct vector {
                    uint8_t input[ZEW_AI_INPUTS];
                    int32_t scores[ZEW_AI_OUTPUTS];
                    int expected;
                };
                static const struct vector vectors[] = {
                """ + rows + """
                };

                int main(void)
                {
                    unsigned int failures = 0;
                    uint32_t minimum = UINT32_MAX, maximum = 0;
                    uint64_t total = 0;
                    const unsigned int count = sizeof(vectors) / sizeof(vectors[0]);
                    for (unsigned int i = 0; i < count; ++i) {
                        int32_t scores[ZEW_AI_OUTPUTS] = {0};
                        uint32_t start = k_cycle_get_32();
                        int index = zew_ai_infer(vectors[i].input, scores);
                        uint32_t cycles = k_cycle_get_32() - start;
                        if (cycles < minimum) minimum = cycles;
                        if (cycles > maximum) maximum = cycles;
                        total += cycles;
                        bool ok = index == vectors[i].expected;
                        for (unsigned int j = 0; j < ZEW_AI_OUTPUTS; ++j)
                            if (scores[j] != vectors[i].scores[j]) ok = false;
                        if (!ok) ++failures;
                        printk("AI vector=%u class=%s cycles=%u %s\\n", i,
                               zew_ai_label(index), (unsigned int)cycles, ok ? "PASS" : "FAIL");
                    }
                    printk("AI cycles min=%u mean=%u max=%u\\n", (unsigned int)minimum,
                           (unsigned int)(total / count), (unsigned int)maximum);
                    printk("AI_RESULT %s vectors=%u failures=%u\\n",
                           failures ? "FAIL" : "PASS", count, failures);
                    return failures ? 1 : 0;
                }
                """;
        if(preprocessing!=null)source=source
            .replace("#include \"zew_ai_model.h\"","#include \"zew_ai_model.h\"\n#include \"zew_ai_preprocess.h\"")
            .replace("    int expected;","    int expected;\n    uint8_t processed[ZEW_AI_INPUTS];")
            .replace("    unsigned int failures = 0;","    struct zew_pre_state pre;\n    zew_pre_reset(&pre);\n    unsigned int failures = 0;")
            .replace("        int index = zew_ai_infer(vectors[i].input, scores);",
                "        uint8_t processed[ZEW_AI_INPUTS] = {0};\n"
                +"        int rc = zew_pre_apply(&pre, vectors[i].input, processed);\n"
                +"        int index = rc == 0 ? zew_ai_infer(processed, scores) : -1;")
            .replace("        bool ok = index == vectors[i].expected;",
                "        bool ok = rc == 0 && index == vectors[i].expected;\n"
                +"        for (unsigned int j = 0; j < ZEW_AI_INPUTS; ++j)\n"
                +"            if (processed[j] != vectors[i].processed[j]) ok = false;");
        source=source.replace("#include \"zew_ai_model.h\"","#include \"zew_ai_model.h\"\n#include \"zew_ai_telemetry.h\"")
            .replace("        uint32_t start = k_cycle_get_32();",
                "        uint32_t frequency = (uint32_t)sys_clock_hw_cycles_per_sec();\n        uint32_t start = k_cycle_get_32();")
            .replace("        if (!ok) ++failures;",
                "        if (!ok) ++failures;\n"
                +"        if (frequency != (uint32_t)sys_clock_hw_cycles_per_sec()) { ++failures; continue; }\n"
                +"        zew_ai_emit(i, frequency, cycles, "
                +(preprocessing==null?"0, vectors[i].input":"1, processed")+", index, scores);");
        Files.createDirectory(root); // exclusive, no overwrite or recursive deletion
        Path src = Files.createDirectory(root.resolve("src"));
        model.exportHeader(src.resolve("zew_ai_model.h"));
        write(src.resolve("zew_ai_telemetry.h"),AiTargetTelemetry.header(model));
        if(preprocessing!=null){
            preprocessing.exportHeader(src.resolve("zew_ai_preprocess.h"));
            write(root.resolve("preprocessing.txt"),preprocessing.recipe());
        }
        write(src.resolve("main.c"), source);
        write(root.resolve("CMakeLists.txt"), """
                # SPDX-License-Identifier: Apache-2.0
                cmake_minimum_required(VERSION 3.20.0)
                find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
                project(zew_ai_application)
                target_sources(app PRIVATE src/main.c)
                """);
        write(root.resolve("prj.conf"), """
                # SPDX-License-Identifier: Apache-2.0
                CONFIG_PRINTK=y
                CONFIG_MAIN_STACK_SIZE=2048
                """);
        write(root.resolve("README.md"), """
                # Generated Zephyr AI application

                CPU reference backend. Source model SHA-256: %s

                Select the intended managed Zephyr/SDK and board, then import
                this directory as an Existing Zephyr Application or run
                west build -p always -b <board> <application-directory>.
                Expect AI_RESULT PASS vectors=3 failures=0 on a successful run.
                ZEWAI-T1 telemetry reports model identity, inputs, class, scores and cycle observations.
                These known-answer inputs are not real-data accuracy validation.
                Cycle-counter measurements include overhead and interruptions.
                No target build, flash, memory or timing has been qualified.
                Preserve the original model, its provenance and applicable
                notices; generated runtime code does not relicense model data.
                """.formatted(model.sha256())+(preprocessing==null?"":
                "\nPreprocessing is included. Known answers process three sequential raw normalized vectors.\n"
                +"Reset preprocessing per session. Measured cycles include preprocessing and inference.\n"));
        // Completion record is last, so interrupted generation is not success.
        write(root.resolve("zew-ai-generation.txt"), "schema=1\nbackend=cpu-reference\nmodel_sha256="
                + model.sha256() + "\n"+(preprocessing==null?"": "preprocessing=included\n") + "status=GENERATED_ONLY\n");
    }

    static String array(int[] values) {
        return "{" + java.util.Arrays.stream(values).mapToObj(Integer::toString)
                .collect(java.util.stream.Collectors.joining(", ")) + "}";
    }

    static void write(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }
}
