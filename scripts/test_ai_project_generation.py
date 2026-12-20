#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Host smoke for generated project C and CMSIS adapter API contract (not Zephyr/CMSIS)."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "plugins/io.github.niwantha33.zew.core/src/io/github/niwantha33/zew/core"

# Original synthetic test double. Not CMSIS-NN code or evidence of its operation.
CMSIS_STUB = r'''
#include <stdint.h>
typedef int arm_cmsis_nn_status;
#define ARM_CMSIS_NN_SUCCESS 0
typedef struct { int32_t n,h,w,c; } cmsis_nn_dims;
typedef struct { void *buf; int32_t size; } cmsis_nn_context;
typedef struct { int32_t min,max; } activation;
typedef struct { int32_t input_offset,filter_offset,output_offset; activation activation; } cmsis_nn_fc_params;
typedef struct { int32_t multiplier,shift; } cmsis_nn_per_tensor_quant_params;
static int fault;
static inline int32_t arm_fully_connected_s8_get_buffer_size(const cmsis_nn_dims *filter)
{ (void)filter; return 0; }
static inline int arm_vector_sum_s8(int32_t *b,int32_t c,int32_t r,const int8_t *w)
{ (void)b; (void)c; (void)r; (void)w; return -1; }
static inline int arm_fully_connected_s8(const cmsis_nn_context *ctx,
 const cmsis_nn_fc_params *p,const cmsis_nn_per_tensor_quant_params *q,
 const cmsis_nn_dims *in,const int8_t *x,const cmsis_nn_dims *filter,
 const int8_t *w,const cmsis_nn_dims *bias,const int32_t *b,const cmsis_nn_dims *out,int8_t *h)
{
 (void)ctx; (void)bias;
 if (p->input_offset || p->filter_offset || p->output_offset ||
     p->activation.min != 0 || p->activation.max != 127 ||
     q->multiplier != 1073741824 || q->shift != 1 ||
     in->c != filter->n || out->c != filter->c) return -1;
 for (int32_t i=0;i<out->c;++i) {
     int32_t a=b[i];
     for (int32_t j=0;j<in->c;++j) a+=(int32_t)w[i*in->c+j]*x[j];
     h[i]=(int8_t)(a<0?0:a>127?127:a);
 }
 if (fault==1) return -1;
 if (fault==2) h[0]=127;
 return 0;
}
'''


def run(*args, capture=False):
    return subprocess.run(list(map(str, args)), cwd=ROOT, check=True,
                          text=True, capture_output=capture, timeout=120)


def main():
    java_home = os.environ.get("JAVA_HOME")
    javac = Path(java_home) / "bin/javac" if java_home else "javac"
    java = Path(java_home) / "bin/java" if java_home else "java"
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        app = root / "app"
        run(javac, "--release", "21", "-d", root, CORE / "AiIntegerModel.java",
            CORE / "AiZephyrProject.java", CORE / "AiDataset.java", CORE / "AiSignalPipeline.java",
            CORE / "AiTargetTelemetry.java",
            ROOT / "tests/core/AiZephyrProjectTests.java")
        run(java, "-cp", root, "AiZephyrProjectTests", app)
        zephyr = root / "zephyr"
        (zephyr / "sys").mkdir(parents=True)
        (zephyr / "kernel.h").write_text("#include <stdint.h>\n"
            "static inline uint32_t k_cycle_get_32(void) { static uint32_t t; return ++t; }\n"
            "static inline uint32_t sys_clock_hw_cycles_per_sec(void) { return 1000000U; }\n")
        (zephyr / "sys/printk.h").write_text("#include <stdio.h>\n#define printk printf\n")
        flags = ["gcc", "-std=c99", "-Wall", "-Wextra", "-Wconversion", "-Werror",
                 "-pedantic", "-fsanitize=undefined", "-fno-sanitize-recover=all", "-I", root]
        executable = root / "demo"
        run(*flags, app / "src/main.c", "-o", executable)
        result = run(executable, capture=True).stdout
        if "AI_RESULT PASS vectors=3 failures=0" not in result:
            raise AssertionError(result)
        processed = root / "processed"
        run(java, "-cp", root, "AiZephyrProjectTests", "--preprocess", processed)
        run(*flags, processed / "src/main.c", "-o", root / "pre-demo")
        output = run(root / "pre-demo", capture=True).stdout
        if "AI_RESULT PASS vectors=3 failures=0" not in output:
            raise AssertionError(output)
        for console, scope in ((result,"infer"), (output,"pipeline")):
            frames=[line.split(",") for line in console.splitlines() if line.startswith("ZEWAI-T1,")]
            if len(frames)!=3 or any(f[2]!=str(i) or f[3:6]!=["1000000","1",scope]
                                     or len(f)!=14 for i,f in enumerate(frames)):
                raise AssertionError(console)
        (root / "arm_nnfunctions.h").write_text(CMSIS_STUB)
        wrapper = root / "adapter.c"
        wrapper.write_text(r'''
#include "zew_ai_cmsis_nn.h"
int main(void) {
    const uint8_t x[ZEW_AI_INPUTS]={60,65,100,10};
    int32_t scores[ZEW_AI_OUTPUTS]={0};
    if (zew_ai_infer_cmsis_checked(x,scores)!=2 ||
        scores[0]!=-37 || scores[1]!=-25 || scores[2]!=62) return 1;
    fault=1;
    scores[0]=123;
    if (zew_ai_infer_cmsis_checked(x,scores)!=-1 || scores[0]!=123) return 2;
    fault=2;
    if (zew_ai_infer_cmsis_checked(x,scores)!=-1 || scores[0]!=123) return 3;
    return 0;
}
''')
        run(*flags, "-I", app / "src", "-I", ROOT / "firmware/ai/adapters",
            wrapper, "-o", root / "adapter")
        run(root / "adapter")
        print("Generated C app: 3/3 known answers; CMSIS API test double: success/error/mismatch passed.")
        print("Not a real Zephyr or CMSIS-NN build.")


if __name__ == "__main__":
    main()
