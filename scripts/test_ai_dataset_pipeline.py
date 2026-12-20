#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile the real Java dataset pipeline and generated C model on the host."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "plugins/io.github.niwantha33.zew.core/src/io/github/niwantha33/zew/core"


def run(*args):
    subprocess.run(list(map(str,args)), cwd=ROOT, check=True, timeout=120)


def main():
    home=os.environ.get("JAVA_HOME")
    javac=Path(home)/"bin/javac" if home else "javac"
    java=Path(home)/"bin/java" if home else "java"
    with tempfile.TemporaryDirectory() as tmp:
        folder=Path(tmp)
        run(javac,"--release","21","-d",folder,
            *(CORE/(name+".java") for name in ("AiIntegerModel","AiDataset","AiDatasetTrainer","AiSensorCapture","AiSignalPipeline","AiInferenceMonitor")),
            ROOT/"tests/core/AiDatasetTests.java",ROOT/"tests/core/AiVisualPipelineTests.java")
        run(java,"-cp",folder,"io.github.niwantha33.zew.core.AiDatasetTests",folder/"model.h")
        run(java,"-cp",folder,"io.github.niwantha33.zew.core.AiVisualPipelineTests",folder/"preprocess.h")
        wrapper=folder/"check.c"
        wrapper.write_text(r'''
#include "model.h"
int main(void) {
    const uint8_t low[ZEW_AI_INPUTS]={5,5}, high[ZEW_AI_INPUTS]={127,127};
    int32_t scores[ZEW_AI_OUTPUTS]={0};
    if (zew_ai_infer(low,scores)!=1) return 1;
    if (zew_ai_infer(high,scores)!=0) return 2;
    return 0;
}
''',encoding="utf-8")
        exe=folder/"check"
        run("gcc","-std=c99","-Wall","-Wextra","-Wconversion","-Werror","-pedantic",
            "-fsanitize=undefined","-fno-sanitize-recover=all",wrapper,"-o",exe)
        run(exe)
        print("Trained model generated C: 2/2 known class checks passed (host only).")
        pre=folder/"precheck.c"
        pre.write_text(r'''
#include "preprocess.h"
int main(void) {
    struct zew_pre_state state;
    uint8_t out[2];
    const uint8_t input[4][2]={{0,127},{20,40},{40,0},{100,80}};
    const uint8_t expected[4][2]={{0,127},{10,88},{23,59},{65,53}};
    const uint8_t bad[2]={128,0};
    zew_pre_reset(&state);
    for (size_t i=0;i<4;i++) {
        if (i==3 && zew_pre_apply(&state,bad,out)!=-1) return 1;
        if (zew_pre_apply(&state,input[i],out)!=0 ||
            out[0]!=expected[i][0] || out[1]!=expected[i][1]) return 2;
    }
    zew_pre_reset(&state);
    if(zew_pre_apply(&state,input[1],out)!=0||out[0]!=20||out[1]!=50)return 3;
    return 0;
}
''',encoding="utf-8")
        run("gcc","-std=c99","-Wall","-Wextra","-Wconversion","-Werror","-pedantic",
            "-fsanitize=undefined","-fno-sanitize-recover=all",pre,"-o",folder/"precheck")
        run(folder/"precheck")
        print("Generated C preprocessing: exact host known answers, invalid input and reset passed.")


if __name__=="__main__":
    main()
