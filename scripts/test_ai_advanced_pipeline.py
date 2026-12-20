#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile actual host pipeline and generated C DSP/trained-model code."""
import os
import csv
from pathlib import Path
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
CORE=ROOT/"plugins/io.github.niwantha33.zew.core/src/io/github/niwantha33/zew/core"


def run(*args):
    subprocess.run(list(map(str,args)),check=True,cwd=ROOT,timeout=120)


def main():
    home=os.environ.get("JAVA_HOME")
    javac=Path(home)/"bin/javac" if home else "javac"
    java=Path(home)/"bin/java" if home else "java"
    with tempfile.TemporaryDirectory() as tmp:
        folder=Path(tmp)
        run(javac,"--release","21","-d",folder,
            *(CORE/(n+".java") for n in ("AiIntegerModel","AiDataset","AiDatasetTrainer",
                 "AiDspFeatures","AiTrainableNetwork","AiTargetTelemetry")),
            ROOT/"tests/core/AiAdvancedPipelineTests.java")
        run(java,"-cp",folder,"io.github.niwantha33.zew.core.AiAdvancedPipelineTests",folder)
        with (folder/"dsp_vectors.csv").open() as stream:
            vectors=[[int(v) for v in r] for r in csv.reader(stream)]
        with (folder/"trained_expected.csv").open() as stream:
            expected=[[int(v) for v in r] for r in csv.reader(stream)]
        assert len(vectors)==256 and all(len(row)==36 for row in vectors)
        assert len(expected)==2 and all(len(row)==2 for row in expected)
        def arr(values):
            return "{"+",".join(map(str,values))+"}"
        rows=",\n".join("{"+arr(row[:32])+","+arr(row[32:])+"}" for row in vectors)
        wrapper=folder/"check.c"
        wrapper.write_text('#include "dsp.h"\n#include "trained.h"\n'
            +'struct vector {int8_t input[32];uint8_t expected[4];};\n'
            +'static const struct vector vectors[]={\n'+rows+'\n};\n'
            +'static const int32_t logits[2][2]={'+",".join(map(arr,expected))+'};\n'
            +r'''
int main(void){
    uint8_t out[4];
    for(size_t i=0;i<sizeof(vectors)/sizeof(vectors[0]);++i){
        if(zew_dsp_extract(vectors[i].input,out)!=0)return 1;
        for(size_t j=0;j<4;j++)if(out[j]!=vectors[i].expected[j])return 2;
    }
    int8_t bad[32]={-128};
    out[0]=42;
    if(zew_dsp_extract(bad,out)!=-1||out[0]!=42)return 3;
    const uint8_t x[2][2]={{5,5},{125,125}};
    int32_t scores[2];
    for(size_t i=0;i<2;i++){
        if(zew_ai_infer(x[i],scores)!=(i==0?1:0))return 4;
        for(size_t j=0;j<2;j++)if(scores[j]!=logits[i][j])return 5;
    }
    return 0;
}
''',encoding="utf-8")
        run("gcc","-std=c99","-Wall","-Wextra","-Wconversion","-Werror","-pedantic",
            "-fsanitize=undefined","-fno-sanitize-recover=all",wrapper,"-o",folder/"check")
        run(folder/"check")
        print("Generated C: 256/256 DSP vectors and 2/2 trained-model logits match Java (host only).")


if __name__=="__main__":
    main()
