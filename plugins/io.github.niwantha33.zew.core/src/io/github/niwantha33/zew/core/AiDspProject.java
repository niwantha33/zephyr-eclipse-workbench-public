// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Generates raw-window DSP + preprocessing + integer inference replay, with bounded benchmark. */
public final class AiDspProject {
    private AiDspProject(){}
    public static void generate(AiIntegerModel model,AiSignalPipeline.Config config,
                                AiDspFeatures.Imported waveform,Path root)throws IOException{
        if(model.inputs()!=4||config.inputs()!=4||waveform==null
                ||root==null||!root.isAbsolute()||!root.equals(root.normalize())||root.getParent()==null
                ||!Files.isDirectory(root.getParent(),LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Select a fresh application directory and four-feature DSP model.");
        for(Path p=root.getParent();p!=null;p=p.getParent())
            if(Files.isSymbolicLink(p))throw new IllegalArgumentException("Linked output parent refused.");
        int[][] raw={new int[32],new int[32],waveform.firstWindow()};
        for(int i=0;i<32;i++)raw[1][i]=(i%2==0?127:-127);
        var pre=new AiSignalPipeline.State(config);
        StringBuilder rows=new StringBuilder();
        for(int[] x:raw){
            int[] dsp=AiDspFeatures.extract(x).features(),features=pre.apply(dsp);
            var result=model.infer(features);
            rows.append("    {").append(AiZephyrProject.array(x)).append(", ")
                .append(AiZephyrProject.array(dsp)).append(", ").append(AiZephyrProject.array(features))
                .append(", ").append(AiZephyrProject.array(result.scores())).append(", ")
                .append(result.index()).append("},\n");
        }
        String source="""
                /* SPDX-License-Identifier: Apache-2.0 */
                #include <zephyr/kernel.h>
                #include <zephyr/sys/printk.h>
                #include <stdint.h>
                #include <stdbool.h>
                #include "zew_ai_pipeline.h"
                #include "zew_ai_telemetry.h"

                struct test {
                    int8_t raw[32];
                    uint8_t dsp[4], features[4];
                    int32_t scores[ZEW_AI_OUTPUTS];
                    int label;
                };
                static const struct test vectors[] = {
                """+rows+"""
                };
                /* Volatile sink keeps benchmark results observable. Console output is outside timed regions. */
                static volatile int32_t sink;
                static int run_pipeline(struct zew_pre_state *state,const int8_t raw[32],
                        uint8_t dsp[4],uint8_t features[4],int32_t scores[ZEW_AI_OUTPUTS])
                {
                    if(zew_dsp_extract(raw,dsp)!=0||zew_pre_apply(state,dsp,features)!=0)return -1;
                    return zew_ai_infer(features,scores);
                }
                /* Volatile dispatch prevents replacing the benchmark with known constant results.
                 * Measured ticks include dispatch and timer overhead.
                 */
                static int (*volatile pipeline_call)(struct zew_pre_state *,const int8_t *,
                        uint8_t *,uint8_t *,int32_t *)=run_pipeline;
                static int (*volatile infer_call)(const uint8_t *,int32_t *)=zew_ai_infer;
                struct stats { uint32_t min,max; uint64_t sum; unsigned int n; };
                static void add(struct stats *s,uint32_t ticks)
                {
                    if(ticks<s->min)s->min=ticks;
                    if(ticks>s->max)s->max=ticks;
                    s->sum+=ticks; ++s->n;
                }
                static void show(const char *name,const struct stats *s)
                {
                    printk("AI_BENCH,%s,%u,%u,%u,%u\\n",name,s->n,(unsigned int)s->min,
                           (unsigned int)(s->sum/s->n),(unsigned int)s->max);
                }
                int main(void)
                {
                    struct zew_pre_state state;
                    struct stats all={UINT32_MAX,0,0,0},infer={UINT32_MAX,0,0,0};
                    uint32_t hz=(uint32_t)sys_clock_hw_cycles_per_sec();
                    unsigned int failures=0;
                    if(hz==0U)return 1;
                    for(unsigned int pass=0;pass<33U;++pass){
                        zew_pre_reset(&state);
                        for(unsigned int i=0;i<3U;++i){
                            uint8_t dsp[4]={0},features[4]={0};
                            int32_t scores[ZEW_AI_OUTPUTS]={0};
                            uint32_t start=k_cycle_get_32();
                            int label=pipeline_call(&state,vectors[i].raw,dsp,features,scores);
                            uint32_t elapsed=k_cycle_get_32()-start;
                            if(hz!=(uint32_t)sys_clock_hw_cycles_per_sec())return 1;
                            bool ok=label==vectors[i].label;
                            for(unsigned int j=0;j<4U;++j)
                                if(dsp[j]!=vectors[i].dsp[j]||features[j]!=vectors[i].features[j])ok=false;
                            for(unsigned int j=0;j<ZEW_AI_OUTPUTS;++j)
                                if(scores[j]!=vectors[i].scores[j])ok=false;
                            if(!ok)++failures;
                            sink=scores[0];
                            if(pass==0U){
                                zew_ai_emit(i,hz,elapsed,1,features,label,scores);
                            }else{
                                add(&all,elapsed);
                                start=k_cycle_get_32();
                                int isolated=infer_call(features,scores);
                                elapsed=k_cycle_get_32()-start;
                                if(hz!=(uint32_t)sys_clock_hw_cycles_per_sec())return 1;
                                add(&infer,elapsed);
                                if(isolated!=label)++failures;
                                for(unsigned int j=0;j<ZEW_AI_OUTPUTS;++j)
                                    if(scores[j]!=vectors[i].scores[j])++failures;
                                sink=scores[0];
                            }
                        }
                    }
                    printk("AI_PROFILE,%u,%u,%u,%u\\n",(unsigned int)sizeof(vectors),
                           (unsigned int)sizeof(state),(unsigned int)sizeof(zew_ai_w1),
                           (unsigned int)(sizeof(zew_ai_w1)+sizeof(zew_ai_w2)+sizeof(zew_ai_b1)+sizeof(zew_ai_b2)));
                    printk("AI_BENCH_HZ,%u\\n",(unsigned int)hz);
                    /* Optional stack scan is outside all measured intervals. */
                #if defined(CONFIG_INIT_STACKS) && defined(CONFIG_THREAD_STACK_INFO)
                    size_t unused=0;
                    if(k_thread_stack_space_get(k_current_get(),&unused)==0&&unused<=UINT32_MAX)
                        printk("AI_STACK_UNUSED,%u\\n",(unsigned int)unused);
                    else printk("AI_STACK_UNAVAILABLE\\n");
                #else
                    printk("AI_STACK_UNAVAILABLE\\n");
                #endif
                    show("pipeline",&all);show("infer",&infer);
                    printk("AI_RESULT %s vectors=99 failures=%u\\n",failures?"FAIL":"PASS",failures);
                    return failures?1:0;
                }
                """;
        Files.createDirectory(root);
        Path src=Files.createDirectory(root.resolve("src"));
        model.exportHeader(src.resolve("zew_ai_model.h"));
        config.exportHeader(src.resolve("zew_ai_preprocess.h"));
        AiDspFeatures.exportHeader(src.resolve("zew_ai_dsp.h"));
        AiZephyrProject.write(src.resolve("zew_ai_telemetry.h"),AiTargetTelemetry.header(model));
        AiZephyrProject.write(src.resolve("zew_ai_pipeline.h"),"""
                /* SPDX-License-Identifier: Apache-2.0 */
                #ifndef ZEW_AI_PIPELINE_H
                #define ZEW_AI_PIPELINE_H
                #include "zew_ai_dsp.h"
                #include "zew_ai_preprocess.h"
                #include "zew_ai_model.h"
                /* Call with a complete uniformly sampled signed window; reset state per session.
                 * Caller owns state and output buffers. No acquisition driver or dynamic allocation.
                 */
                static inline int zew_ai_process_window(struct zew_pre_state *state,
                        const int8_t raw[32],uint8_t features[4],int32_t scores[ZEW_AI_OUTPUTS])
                {
                    uint8_t dsp[4];
                    if(state==NULL||raw==NULL||features==NULL||scores==NULL)return -1;
                    if(zew_dsp_extract(raw,dsp)!=0||zew_pre_apply(state,dsp,features)!=0)return -1;
                    return zew_ai_infer(features,scores);
                }
                #endif
                """);
        AiZephyrProject.write(src.resolve("main.c"),source);
        AiZephyrProject.write(root.resolve("CMakeLists.txt"),"""
                # SPDX-License-Identifier: Apache-2.0
                cmake_minimum_required(VERSION 3.20.0)
                find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
                project(zew_ai_dsp_application)
                target_sources(app PRIVATE src/main.c)
                """);
        AiZephyrProject.write(root.resolve("prj.conf"),"""
                # SPDX-License-Identifier: Apache-2.0
                CONFIG_PRINTK=y
                CONFIG_MAIN_STACK_SIZE=4096
                """);
        AiZephyrProject.write(root.resolve("stack-profile.conf"),"""
                # SPDX-License-Identifier: Apache-2.0
                CONFIG_INIT_STACKS=y
                CONFIG_THREAD_STACK_INFO=y
                """);
        AiZephyrProject.write(root.resolve("preprocessing.txt"),config.recipe()
                +"dsp=fft32-rms-bands-v1\nsample_period_us="+waveform.periodUs()
                +"\nwaveform_sha256="+waveform.waveformSha256()+"\n");
        AiZephyrProject.write(root.resolve("README.md"),"""
                # DSP replay and benchmark application
                Build with the normal Zephyr board/SDK selection. Three raw known-answer windows,
                one warm-up pass and 32 measured passes (96 observations per scope).
                Expect AI_RESULT PASS vectors=99 failures=0. First three frames are target telemetry.
                AI_PROFILE gives fixture bytes, preprocessing state bytes, first weight bytes and
                model parameter bytes (not total RAM/flash or stack high-water mark).
                AI_BENCH reports observed counter ticks, not WCET. No automatic flashing.
                Optional -DEXTRA_CONF_FILE=stack-profile.conf enables the main-thread unused-stack scan
                on supporting configurations. This is not a full-system stack or heap measurement.
                For live acquisition call zew_ai_process_window with your board-specific uniform
                32-sample signed buffer and reset the preprocessing state per recording.
                Preserve model/waveform rights; this example embeds the first imported raw window.
                """);
        AiZephyrProject.write(root.resolve("zew-ai-generation.txt"),"schema=1\nbackend=cpu-reference-dsp\nmodel_sha256="
            +model.sha256()+"\nwaveform_sha256="+waveform.waveformSha256()+"\nstatus=GENERATED_ONLY\n");
    }
}
