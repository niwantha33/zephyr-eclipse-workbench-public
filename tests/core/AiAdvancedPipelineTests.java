// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

public final class AiAdvancedPipelineTests {
    private static void check(boolean ok){if(!ok)throw new AssertionError("Advanced AI regression");}
    private static void equal(int[] a,int... b){check(Arrays.equals(a,b));}
    private static String csv(int[] a){return AiDataset.csv(a);}
    private static void reject(Runnable fn){
        try{fn.run();throw new AssertionError("Invalid input accepted");}
        catch(IllegalArgumentException expected){}
    }
    private static String frame(AiIntegerModel m,int seq,int hz,int cycles,int[] x,boolean wrong){
        var result=m.infer(x);int[] scores=result.scores();
        if(wrong)scores[0]++;
        return "ZEWAI-T1,"+m.sha256()+","+seq+","+hz+","+cycles+",infer,"+csv(x)+","+result.index()+","+csv(scores);
    }
    public static void main(String[] args)throws Exception{
        int[] zero=new int[32],dc=new int[32],nyquist=new int[32],impulse=new int[32];
        Arrays.fill(dc,64);impulse[0]=127;
        for(int i=0;i<32;i++)nyquist[i]=(i%2==0?127:-127);
        equal(AiDspFeatures.extract(zero).features(),0,0,0,0);
        equal(AiDspFeatures.extract(dc).features(),64,0,0,0);
        equal(AiDspFeatures.extract(nyquist).features(),127,0,0,127);
        equal(AiDspFeatures.extract(impulse).features(),22,1,1,2);
        for(int bin:new int[]{2,5,10}){
            int[] wave=new int[32];
            for(int i=0;i<32;i++)wave[i]=(int)Math.round(100*Math.cos(2*Math.PI*bin*i/32));
            var spectrum=AiDspFeatures.extract(wave);
            check(spectrum.features()[0]>=69&&spectrum.features()[0]<=71);
            int band=bin<=3?1:bin<=7?2:3;
            check(spectrum.features()[band]>=37&&spectrum.features()[band]<=41);
            for(int b=1;b<4;b++)if(b!=band)check(spectrum.features()[b]==0);
            long[] p=spectrum.power();
            for(int k=0;k<=16;k++){
                double re=0,im=0;
                for(int j=0;j<32;j++){re+=wave[j]*Math.cos(2*Math.PI*k*j/32);im-=wave[j]*Math.sin(2*Math.PI*k*j/32);}
                check(Math.abs(Math.sqrt(p[k])-Math.hypot(re,im))<20);
            }
        }
        reject(()->AiDspFeatures.extract(new int[31]));int[] bad=new int[32];bad[0]=-128;
        reject(()->AiDspFeatures.extract(bad));
        Path waveform=Files.createTempFile("zew-waveform",".csv");
        try{
            StringBuilder text=new StringBuilder("session,split,timestamp_us,label,sample\n");
            for(int i=0;i<64;i++)text.append(i<32?"a,train,":"b,validation,")
                .append((i%32)*1000).append(i<32?",low,64\n":",high,"+nyquist[i%32]+"\n");
            Files.writeString(waveform,text);
            var imported=AiDspFeatures.importWaveform(waveform,1000);
            check(imported.windows()==2&&imported.dataset().rows().size()==2&&imported.waveformSha256().length()==64);
            equal(imported.dataset().rows().get(1).features(),127,0,0,127);
            try{AiDspFeatures.importWaveform(waveform,2000);throw new AssertionError("Wrong period accepted");}
            catch(IllegalArgumentException expected){}
        }finally{Files.delete(waveform);}
        StringBuilder csv=new StringBuilder("session,split,timestamp_us,label,f0,f1\n");
        for(int i=0;i<40;i++){
            csv.append("a,train,").append(i).append(",low,").append(i%15).append(",10\n");
            csv.append("b,train,").append(i).append(",high,").append(110+i%15).append(",120\n");
        }
        csv.append("c,validation,0,low,5,5\nd,validation,0,high,125,125\n");
        var dataset=AiDataset.parse(csv.toString().getBytes(StandardCharsets.UTF_8));
        var result=AiTrainableNetwork.train(dataset,8,50,()->false);
        check(result.algorithm().equals("trainable-dense-qat-ste-v1")&&result.history().size()==50);
        check(!result.details().contains("first_layer_quantized_parameters_changed=0\n"));
        check(result.quantizedValidation().correct()==2);
        check(result.modelText().equals(AiTrainableNetwork.train(dataset,8,50,()->false).modelText()));
        var altered=AiDataset.parse(csv.toString().replace("low,5,5","low,125,125").getBytes(StandardCharsets.UTF_8));
        check(result.modelText().equals(AiTrainableNetwork.train(altered,8,50,()->false).modelText()));
        try{AiTrainableNetwork.train(dataset,8,50,()->true);throw new AssertionError("Cancellation ignored");}
        catch(java.util.concurrent.CancellationException expected){}
        var m=result.model();var monitor=new AiTargetTelemetry(m);
        int[] x={5,5};
        monitor.accept(frame(m,0,1000000,10,x,false));
        reject(()->monitor.accept(frame(m,2,1000000,10,x,false)));
        reject(()->monitor.accept(frame(m,1,2000000,10,x,false)));
        reject(()->monitor.accept(frame(m,1,1000000,10,x,false).replace(m.sha256(),"a".repeat(64))));
        monitor.accept(frame(m,1,1000000,30,x,true));
        var snapshot=monitor.snapshot();
        check(snapshot.samples()==2&&snapshot.mismatches()==1&&snapshot.minCycles()==10&&snapshot.meanCycles()==20
              &&snapshot.maxCycles()==30&&snapshot.history().get(1).microseconds()==30);
        try(var receiver=new DatagramSocket(0,InetAddress.getByName("127.0.0.1"));
            var sender=new DatagramSocket()){
            var live=new AiTargetTelemetry(m);
            byte[] line=frame(m,0,1000000,42,x,false).getBytes(StandardCharsets.UTF_8);
            sender.send(new DatagramPacket(line,line.length,receiver.getLocalAddress(),receiver.getLocalPort()));
            live.receive(receiver,1,2,()->false);
            check(live.snapshot().samples()==1&&live.snapshot().mismatches()==0);
        }
        if(args.length==1){
            Path dir=Path.of(args[0]);
            AiDspFeatures.exportHeader(dir.resolve("dsp.h"));
            m.exportHeader(dir.resolve("trained.h"));
            StringBuilder vectors=new StringBuilder();
            Random rng=new Random(123);
            for(int i=0;i<256;i++){
                int[] input=new int[32];
                for(int j=0;j<32;j++)input[j]=rng.nextInt(255)-127;
                vectors.append(csv(input)).append(',').append(csv(AiDspFeatures.extract(input).features())).append('\n');
            }
            Files.writeString(dir.resolve("dsp_vectors.csv"),vectors);
            Files.writeString(dir.resolve("trained_expected.csv"),csv(m.infer(new int[]{5,5}).scores())+"\n"+
                csv(m.infer(new int[]{125,125}).scores())+"\n");
        }else if(args.length!=0)throw new IllegalArgumentException("Unexpected arguments");
        System.out.println("DSP reference, two-layer training, validation isolation and target telemetry fixtures passed.");
    }
}
