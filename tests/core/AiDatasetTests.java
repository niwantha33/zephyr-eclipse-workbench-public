// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CancellationException;

public final class AiDatasetTests {
    private static final String HEADER = "session,split,timestamp_us,label,f0,f1\n";
    private static final String FIXTURE = HEADER
            +"trainA,train,0,low,0,10\ntrainA,train,100,low,10,15\n"
            +"trainB,train,0,high,110,120\ntrainB,train,100,high,120,110\n"
            +"validA,validation,0,low,15,20\nvalidA,validation,100,low,5,5\n"
            +"validB,validation,0,high,100,115\nvalidB,validation,100,high,127,127\n";
    private static void check(boolean value) { if (!value) throw new AssertionError("AI dataset regression"); }
    private static AiDataset parse(String text) throws Exception {
        return AiDataset.parse(text.getBytes(StandardCharsets.UTF_8));
    }
    private static void reject(String text) throws Exception {
        try { parse(text); throw new AssertionError("Invalid dataset accepted"); }
        catch (IllegalArgumentException expected) {}
    }
    private static void send(DatagramSocket sender, DatagramSocket receiver, String text) throws Exception {
        byte[] data=text.getBytes(StandardCharsets.UTF_8);
        sender.send(new DatagramPacket(data,data.length,receiver.getLocalAddress(),receiver.getLocalPort()));
    }
    public static void main(String[] args) throws Exception {
        AiDataset d=parse(FIXTURE);
        check(d.inputs()==2 && d.rows().size()==8 && d.labels().equals(java.util.List.of("high","low")));
        int[] leaked=d.rows().get(0).features();leaked[0]=127;
        check(d.rows().get(0).features()[0]==0);
        reject(FIXTURE.replace("validA,validation,0","trainA,validation,200"));
        reject(FIXTURE.replace("trainA,train,100","trainA,train,0"));
        reject(FIXTURE.replace("0,10\n","128,10\n"));
        reject(FIXTURE.replace("low,0,10","=formula,0,10"));
        reject(FIXTURE.replace("f0,f1","f1,f0"));
        reject(HEADER);
        try { d.merge(d); throw new AssertionError("Overlapping session accepted"); }
        catch (IllegalArgumentException expected) {}
        AiDataset added=d.merge(parse(HEADER+"other,train,0,low,4,5\n"));
        check(added.rows().size()==9);
        var a=AiDatasetTrainer.train(d,20,()->false);
        var b=AiDatasetTrainer.train(d,20,()->false);
        check(a.modelText().equals(b.modelText()) && a.report().equals(b.report()));
        check(a.quantizedValidation().correct()==4 && a.floatValidationCorrect()==4
                && a.quantizedTrain().correct()==4 && a.scale()>0 && a.maxValidationLogitError()>=0);
        check(a.quantizedValidation().confusion().equals(java.util.List.of(java.util.List.of(2,0),java.util.List.of(0,2))));
        check(d.replay(a.model(),"all").correct()==8);
        // Changing validation inputs does not change the trained model.
        var altered=AiDatasetTrainer.train(parse(FIXTURE.replace("15,20","120,120")),20,()->false);
        check(altered.modelText().equals(a.modelText()) && altered.quantizedValidation().correct()<4);
        try { AiDatasetTrainer.train(parse(HEADER+"only,train,0,low,0,0\n"),20,()->false);
            throw new AssertionError("Missing validation accepted"); }
        catch (IllegalArgumentException expected) {}
        try { AiDatasetTrainer.train(d,20,()->true);throw new AssertionError("Cancellation ignored"); }
        catch(CancellationException expected){}
        Path folder=Files.createTempDirectory("zew-dataset-test");
        try {
            Path csv=folder.resolve("data.csv");d.save(csv);
            check(AiDataset.load(csv).sha256().equals(d.sha256()));
            try{d.save(csv);throw new AssertionError("Overwrite accepted");}
            catch(java.nio.file.FileAlreadyExistsException expected){}
        } finally {Files.deleteIfExists(folder.resolve("data.csv"));Files.delete(folder);}
        InetAddress loop=InetAddress.getByName("127.0.0.1");
        try(DatagramSocket receiver=new DatagramSocket(0,loop); DatagramSocket sender=new DatagramSocket(0,loop)){
            var config=new AiSensorCapture.Config(receiver.getLocalPort(),2,2,2,"live","train","high");
            send(sender,receiver,"ZEWAI1,0,100,7,8");
            send(sender,receiver,"ZEWAI1,1,200,9,10");
            var capture=AiSensorCapture.receive(receiver,config,()->false);
            check(capture.rows().size()==2 && Arrays.equals(capture.rows().get(1).features(),new int[]{9,10}));
            send(sender,receiver,"ZEWAI1,1,300,7,8");
            try{AiSensorCapture.receive(receiver,config,()->false);throw new AssertionError("Gap accepted");}
            catch(java.io.IOException expected){}
            try{AiSensorCapture.receive(receiver,config,()->true);throw new AssertionError("Cancellation ignored");}
            catch(CancellationException expected){}
        }
        if(args.length==1)a.model().exportHeader(Path.of(args[0]));
        else if(args.length!=0)throw new IllegalArgumentException("Unexpected test argument");
        System.out.println("Dataset session isolation, deterministic training, quantization, replay, export and real loopback tests passed.");
    }
}
