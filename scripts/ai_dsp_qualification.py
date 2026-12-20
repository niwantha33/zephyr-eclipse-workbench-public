#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Local DSP benchmark/ELF evidence. Never confers target or release approval."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

from ai_executorch_export import parse, reference
from memory_profiler import inspect_map

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT))
from zew_evidence.elf_sections import inspect_sections
from zew_evidence.collector import InputError


def read(path,limit):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Select regular evidence files")
    before=path.stat()
    with path.open("rb") as stream:
        raw=stream.read(limit+1)
    after=path.stat()
    if (not 0<len(raw)<=limit or len(raw)!=before.st_size
            or (before.st_size,before.st_mtime_ns,before.st_ino)!=(after.st_size,after.st_mtime_ns,after.st_ino)):
        raise ValueError("Evidence empty, oversized or changed")
    return raw


def sha(raw):
    return hashlib.sha256(raw).hexdigest()


def uint(value,maximum=0xffffffff):
    if not re.fullmatch(r"0|[1-9][0-9]{0,9}",value) or int(value)>maximum:
        raise ValueError("Invalid unsigned value")
    return int(value)


def console_report(raw,model_raw):
    model=parse(model_raw)
    n,h,k,*_=model
    if n!=4:raise ValueError("Expected four-feature DSP model")
    frames,benches,profile,hz,final=[],{},None,None,None
    stack_seen=False
    stack_unused=None
    for line in raw.decode("utf-8").splitlines():
        if len(line)>4096:raise ValueError("Overlong console line")
        if final is not None and line.startswith(("ZEWAI-T1,","AI_BENCH","AI_PROFILE","AI_RESULT","AI_STACK")):
            raise ValueError("Multiple or out-of-order runs")
        fields=line.split(",")
        if fields[0]=="ZEWAI-T1":
            if (len(fields)!=7+n+k or fields[1]!=sha(model_raw) or fields[2]!=str(len(frames))
                    or len(frames)>=3 or fields[5]!="pipeline"):
                raise ValueError("Wrong model, sequence or telemetry scope")
            frequency=uint(fields[3]);ticks=uint(fields[4])
            if not frequency:raise ValueError("Zero counter frequency")
            x=[uint(v,127) for v in fields[6:6+n]]
            index=uint(fields[6+n],k-1)
            expected=reference(model,x)
            if (fields[7+n:]!=list(map(str,expected)) or index!=max(range(k),key=expected.__getitem__)):
                raise ValueError("Reference mismatch")
            frames.append({"frequency_hz":frequency,"cycles":ticks})
        elif fields[0]=="AI_PROFILE":
            if profile is not None or len(fields)!=5:raise ValueError("Invalid memory observation")
            fixture,state,first,params=map(uint,fields[1:])
            if first!=n*h or params!=n*h+h*k+4*(h+k) or not fixture or not state:
                raise ValueError("Model or memory observation differs")
            profile={"fixture_object_bytes":fixture,"preprocessing_state_bytes":state,"parameter_bytes":params}
        elif fields[0]=="AI_BENCH_HZ":
            if hz is not None or len(fields)!=2:raise ValueError("Duplicate or invalid clock")
            hz=uint(fields[1])
            if not hz:raise ValueError("Zero clock")
        elif fields[0] in ("AI_STACK_UNUSED","AI_STACK_UNAVAILABLE"):
            if stack_seen:raise ValueError("Duplicate stack observation")
            stack_seen=True
            if fields[0]=="AI_STACK_UNUSED" and len(fields)==2:
                stack_unused=uint(fields[1])
            elif fields!=["AI_STACK_UNAVAILABLE"]:
                raise ValueError("Invalid stack observation")
        elif fields[0]=="AI_BENCH":
            if len(fields)!=6 or fields[1] not in ("pipeline","infer") or fields[1] in benches:
                raise ValueError("Unexpected benchmark scope")
            count,minimum,mean,maximum=map(uint,fields[2:])
            if count!=96 or not minimum<=mean<=maximum:raise ValueError("Incomplete or invalid benchmark")
            benches[fields[1]]={"samples":count,"min_cycles":minimum,"mean_cycles_floor":mean,"max_cycles":maximum}
        elif line.startswith("AI_RESULT"):
            if line!="AI_RESULT PASS vectors=99 failures=0":raise ValueError("Target known-answer failure")
            final=line
    if (len(frames)!=3 or profile is None or not hz or set(benches)!={"pipeline","infer"}
            or not final or any(f["frequency_hz"]!=hz for f in frames)):
        raise ValueError("Incomplete or inconsistent target report")
    for b in benches.values():
        b["mean_us_floor_cycles"]=1e6*b["mean_cycles_floor"]/hz
    return {"status":"REPORTED_KNOWN_ANSWERS_MATCH","clock_hz":hz,"warmup_frames":frames,
            "benchmark":benches,"reported_objects":profile,
            "main_thread_unused_stack_bytes_reported":stack_unused,
            "raw_dsp_correctness":"self-reported-by-firmware-not-independently-verified"}


def union_size(intervals):
    end=0;total=0
    for start,stop in sorted(intervals):
        if stop>max(start,end):
            total+=stop-max(start,end)
        end=max(end,stop)
    return total


def memory_report(elf,map_path):
    raw=read(elf,128*1024**2)
    sections=inspect_sections(elf)
    if not sections:raise ValueError("No allocated ELF sections")
    before=sha(raw);del raw
    if sha(read(elf,128*1024**2))!=before:raise ValueError("ELF changed during inspection")
    layout=inspect_map(map_path)
    if len({r["name"] for r in layout["memory_regions"]})!=len(layout["memory_regions"]):
        raise ValueError("Duplicate memory-region names")
    by_region={}
    unknown=[]
    for section in sections:
        lo=section["address"];hi=lo+section["bytes"]
        matches=[r["name"] for r in layout["memory_regions"] if r["origin"]<=lo and hi<=r["end_exclusive"]]
        if len(matches)==1:by_region.setdefault(matches[0],[]).append((lo,hi))
        else:unknown.append((lo,hi))
    regions=[{"name":r["name"],"kind_hint":r["kind"],"region_bytes":r["size_bytes"],
              "allocated_vma_union_bytes":union_size(by_region.get(r["name"],[]))}
             for r in layout["memory_regions"]]
    return {"elf_sha256":before,"map_sha256":layout["provenance"]["sha256"],
            "allocated_vma_union_bytes":union_size([(s["address"],s["address"]+s["bytes"]) for s in sections]),
            "unassigned_vma_union_bytes":union_size(unknown),"regions":regions,
            "runtime_stack_high_water_bytes":None,"physical_flash_bytes":None,"runtime_ram_bytes":None,
            "status":"ELF_ALLOCATED_VMA_AND_MAP_REGION_OBSERVATION"}


def qualify(model_path,log_path,elf,map_path):
    model=read(model_path,32768);log=read(log_path,1024**2)
    return {"schema":1,"status":"LOCAL_EVIDENCE_ONLY","model_sha256":sha(model),
            "console_sha256":sha(log),"console":console_report(log,model),
            "memory":memory_report(elf,map_path),"elf_console_model_binding_verified":False,
            "hardware_qualified":False,"licence_approved":False,"release_approved":False,
            "limitations":["Console is unauthenticated and may be synthetic or stale.",
                           "ELF VMA union is static allocation, not physical flash or runtime RAM.",
                           "No proof that ELF, map, model and log originate from the same build/device.",
                           "Optional main-thread unused-stack value is reported, not authenticated or whole-system usage.",
                           "No WCET, power, real-data accuracy or whole-system runtime memory measurement."]}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ("model","log","elf","map","output"):
        p.add_argument("--"+name,type=Path,required=True)
    args=p.parse_args()
    report=qualify(args.model,args.log,args.elf,args.map)
    with args.output.open("x",encoding="utf-8",newline="\n") as stream:
        json.dump(report,stream,indent=2,sort_keys=True);stream.write("\n")
    print("LOCAL_EVIDENCE_ONLY")


if __name__=="__main__":
    try:main()
    except (ValueError,OSError,InputError) as error:
        print("ERROR:",error,file=sys.stderr);sys.exit(2)
