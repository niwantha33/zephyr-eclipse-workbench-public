// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.nio.file.Files;
import java.nio.file.Path;

public final class AiDspDeploymentTests {
    public static void main(String[] args)throws Exception{
        if(args.length>1)throw new IllegalArgumentException("New output folder required.");
        Path temp=args.length==0?Files.createTempDirectory("zew-dsp-deploy"):null;
        Path dest=args.length==0?temp.resolve("app"):Path.of(args[0]).toAbsolutePath();
        var model=AiIntegerModel.load(Path.of("firmware/ai/cpu_demo/synthetic.zewai"));
        Path raw=Files.createTempFile("zew-dsp-wave",".csv");
        try{
            StringBuilder csv=new StringBuilder("session,split,timestamp_us,label,sample\n");
            for(int i=0;i<32;i++)csv.append("s,train,").append(i*1000).append(",normal,").append(i-16).append('\n');
            Files.writeString(raw,csv);
            var waveform=AiDspFeatures.importWaveform(raw,1000);
            int[] copy=waveform.firstWindow();copy[0]=127;
            if(waveform.firstWindow()[0]!=-16)throw new AssertionError("Mutable waveform");
            var config=new AiSignalPipeline.Config(4,150,-10,3);
            AiDspProject.generate(model,config,waveform,dest);
            if(!Files.readString(dest.resolve("src/zew_ai_dsp.h")).equals(AiDspFeatures.header())
                ||!Files.readString(dest.resolve("src/zew_ai_preprocess.h")).equals(config.header())
                ||!Files.readString(dest.resolve("zew-ai-generation.txt")).contains(waveform.waveformSha256()))
                throw new AssertionError("Generated identity differs");
            String source=Files.readString(dest.resolve("src/main.c"));
            try{AiDspProject.generate(model,config,waveform,dest);throw new AssertionError("Overwrite allowed");}
            catch(java.nio.file.FileAlreadyExistsException expected){}
            if(!Files.readString(dest.resolve("src/main.c")).equals(source))throw new AssertionError("Changed existing source");
        }finally{
            Files.delete(raw);
            if(temp!=null)try(var paths=Files.walk(temp)){
                for(Path p:paths.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);
            }
        }
        System.out.println("DSP deployment identity, raw window and no-overwrite fixture passed.");
    }
}
