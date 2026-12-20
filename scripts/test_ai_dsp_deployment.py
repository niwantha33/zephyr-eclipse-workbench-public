#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Generated raw DSP application host regression; timer and console are test doubles."""
import os
from pathlib import Path
import subprocess
import tempfile

from ai_dsp_qualification import console_report, qualify

ROOT=Path(__file__).resolve().parents[1]
CORE=ROOT/"plugins/io.github.niwantha33.zew.core/src/io/github/niwantha33/zew/core"
MODEL=ROOT/"firmware/ai/cpu_demo/synthetic.zewai"


def run(*args,capture=False):
    return subprocess.run(list(map(str,args)),cwd=ROOT,check=True,timeout=120,capture_output=capture)


def main():
    home=os.environ.get("JAVA_HOME")
    javac=Path(home)/"bin/javac" if home else "javac"
    java=Path(home)/"bin/java" if home else "java"
    with tempfile.TemporaryDirectory() as tmp:
        folder=Path(tmp);app=folder/"app"
        run(javac,"--release","21","-d",folder,
            *(CORE/(name+".java") for name in ("AiDataset","AiIntegerModel","AiSignalPipeline",
               "AiDspFeatures","AiTargetTelemetry","AiZephyrProject","AiDspProject")),
            ROOT/"tests/core/AiDspDeploymentTests.java")
        run(java,"-cp",folder,"io.github.niwantha33.zew.core.AiDspDeploymentTests",app)
        (folder/"zephyr/sys").mkdir(parents=True)
        (folder/"zephyr/kernel.h").write_text("#include <stdint.h>\n#include <stddef.h>\n"
            "static inline uint32_t k_cycle_get_32(void){static uint32_t t;return ++t;}\n"
            "static inline uint32_t sys_clock_hw_cycles_per_sec(void){return 1000000U;}\n"
            "static inline void *k_current_get(void){return NULL;}\n"
            "static inline int k_thread_stack_space_get(void *t,size_t *unused){(void)t;*unused=512;return 0;}\n")
        (folder/"zephyr/sys/printk.h").write_text("#include <stdio.h>\n#define printk printf\n")
        elf=folder/"demo.elf";map_path=folder/"demo.map"
        run("gcc","-std=c99","-O2","-Wall","-Wextra","-Wconversion","-Werror","-pedantic",
            "-fsanitize=undefined","-fno-sanitize-recover=all","-I",folder,
            app/"src/main.c","-Wl,-Map,"+str(map_path),"-o",elf)
        console=run(elf,capture=True).stdout
        log=folder/"console.txt";log.write_bytes(console)
        report=qualify(MODEL,log,elf,map_path)
        assert report["console"]["benchmark"]["pipeline"]["samples"]==96
        assert report["console"]["benchmark"]["infer"]["samples"]==96
        assert report["console"]["benchmark"]["infer"]["min_cycles"]==1
        assert report["memory"]["allocated_vma_union_bytes"]>0
        assert report["console"]["main_thread_unused_stack_bytes_reported"] is None
        assert not report["hardware_qualified"] and not report["elf_console_model_binding_verified"]
        stack=folder/"stack.elf"
        run("gcc","-std=c99","-O2","-Wall","-Wextra","-Wconversion","-Werror","-pedantic",
            "-DCONFIG_INIT_STACKS=1","-DCONFIG_THREAD_STACK_INFO=1","-I",folder,app/"src/main.c","-o",stack)
        assert console_report(run(stack,capture=True).stdout,MODEL.read_bytes())["main_thread_unused_stack_bytes_reported"]==512
        for altered in (console.replace(b"vectors=99 failures=0",b"vectors=99 failures=1"),
                        console.replace(b"AI_BENCH,infer,96",b"AI_BENCH,infer,95"),
                        console.replace(b",0,1000000,",b",1,1000000,",1),
                        console.replace(b"AI_RESULT",b"MISSING")):
            try:console_report(altered,MODEL.read_bytes())
            except ValueError:continue
            raise AssertionError("Malformed report accepted")
        print("DSP generated application: 99/99 pipeline checks; 96 benchmark observations per scope.")
        print("Host timer fixture only; exact ELF/map and console evidence checks passed.")


if __name__=="__main__":
    main()
