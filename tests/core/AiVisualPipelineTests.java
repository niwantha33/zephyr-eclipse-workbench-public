// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

public final class AiVisualPipelineTests {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Visual AI pipeline regression");
    }
    private static void equal(int[] a,int... b) { check(Arrays.equals(a,b)); }
    private static AiDataset dataset(String rows) throws Exception {
        return AiDataset.parse(("session,split,timestamp_us,label,f0,f1\n"+rows)
                .getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args)throws Exception {
        var config=new AiSignalPipeline.Config(2,150,-10,3);
        var state=new AiSignalPipeline.State(config);
        equal(state.apply(new int[]{0,127}),0,127);
        equal(state.apply(new int[]{20,40}),10,88);
        equal(state.apply(new int[]{40,0}),23,59);
        try {state.apply(new int[]{128,0});throw new AssertionError("Invalid sample accepted");}
        catch(IllegalArgumentException expected){}
        equal(state.apply(new int[]{100,80}),65,53);
        state.reset();
        equal(state.apply(new int[]{20,40}),20,50);
        var raw=dataset("a,train,0,low,0,127\nb,validation,0,high,20,40\n"
                        +"a,train,100,low,20,40\nb,validation,100,high,40,0\n");
        var processed=AiSignalPipeline.apply(raw,config);
        equal(processed.rows().get(0).features(),0,127);
        equal(processed.rows().get(1).features(),20,50);
        equal(processed.rows().get(2).features(),10,88);
        equal(processed.rows().get(3).features(),35,25);
        equal(raw.rows().get(2).features(),20,40);
        check(AiSignalPipeline.apply(raw,new AiSignalPipeline.Config(2,100,0,1)).text().equals(raw.text()));
        var data=dataset("a,train,0,low,0,10\na,train,100,low,10,15\n"
                         +"b,train,0,high,110,120\nb,train,100,high,120,110\n"
                         +"c,validation,0,low,15,20\nd,validation,0,high,100,115\n");
        for(var polarity:AiDatasetTrainer.Polarity.values()){
            var design=new AiDatasetTrainer.Design(40,polarity);
            int[] w=design.weights(2),b=design.biases(2);
            for(int a=0;a<128;a+=7)for(int v=0;v<128;v+=9){
                int[] x={a,v};int[] expected=design.features(x);
                for(int j=0;j<expected.length;j++)
                    check(expected[j]==Math.min(127,Math.max(0,w[j*2]*a+w[j*2+1]*v+b[j]))/8);
            }
            var result=AiDatasetTrainer.train(data,6,design,()->false);
            check(result.model().hidden()==design.units(2)&&result.history().size()==6);
            check(result.history().get(5).number()==6
                    &&result.history().get(5).validationCorrect()==result.floatValidationCorrect());
            var modified=dataset(data.text().substring(data.text().indexOf('\n')+1)
                    .replace("15,20","120,120"));
            check(AiDatasetTrainer.train(modified,6,design,()->false).modelText().equals(result.modelText()));
        }
        var model=AiDatasetTrainer.train(data,10,()->false).model();
        var monitor=new AiInferenceMonitor(model,new AiSignalPipeline.Config(2,100,0,1),0);
        for(int i=0;i<125;i++)monitor.accept(new AiDataset.Sample("session","validation",i,"low",new int[]{0,0}));
        var snapshot=monitor.snapshot();
        check(snapshot.samples()==125&&snapshot.history().size()==120
                &&snapshot.history().get(0).timestampUs()==5
                &&snapshot.counts().stream().mapToInt(Integer::intValue).sum()==125
                &&snapshot.latestClass().equals(model.infer("0,0").label())
                &&snapshot.minNanos()<=snapshot.meanNanos()&&snapshot.meanNanos()<=snapshot.maxNanos());
        try{monitor.accept(new AiDataset.Sample("other","validation",125,"low",new int[]{0,0}));
            throw new AssertionError("Session change accepted");}
        catch(IllegalArgumentException expected){}
        try(var receiver=new DatagramSocket(0,InetAddress.getByName("127.0.0.1"));
            var sender=new DatagramSocket()){
            var live=new AiInferenceMonitor(model,config,1);
            for(String line:new String[]{"ZEWAI1,0,0,0,127","ZEWAI1,1,100,20,40"}){
                byte[] bytes=line.getBytes(StandardCharsets.UTF_8);
                sender.send(new DatagramPacket(bytes,bytes.length,receiver.getLocalAddress(),receiver.getLocalPort()));
            }
            var capture=new AiSensorCapture.Config(receiver.getLocalPort(),2,2,2,"capture","validation","unlabelled");
            AiSensorCapture.receive(receiver,capture,()->false,live::accept);
            check(live.snapshot().samples()==2&&live.snapshot().history().get(1).processed()==88
                    &&live.snapshot().latestClass().equals(model.infer("10,88").label()));
        }
        if(args.length==1)config.exportHeader(Path.of(args[0]));
        else if(args.length!=0)throw new IllegalArgumentException("Unexpected arguments");
        System.out.println("Signal preprocessing, design, history and live loopback fixtures passed.");
    }
}
