// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Target-reported cycle observations and exact host-reference comparison. Not attestation. */
public final class AiTargetTelemetry {
    public record Point(int sequence,long cycles,long hz,String scope,String predicted,boolean match) {
        public double microseconds(){return 1_000_000.0*cycles/hz;}
    }
    public record Snapshot(int samples,int mismatches,long minCycles,double meanCycles,long maxCycles,
                           long frequencyHz,String scope,List<Point> history) {}
    private final AiIntegerModel model;
    private final ArrayDeque<Point> history=new ArrayDeque<>();
    private int count,mismatches;
    private long hz,min=Long.MAX_VALUE,max,total;
    private String scope;
    public AiTargetTelemetry(AiIntegerModel model){this.model=java.util.Objects.requireNonNull(model);}

    private static long unsigned(String text,long max){
        if(!text.matches("0|[1-9][0-9]{0,9}"))throw new IllegalArgumentException("Invalid unsigned telemetry field.");
        long n=Long.parseLong(text);
        if(n>max)throw new IllegalArgumentException("Telemetry field outside range.");
        return n;
    }
    public synchronized void accept(String line) {
        if(line==null||line.length()>512||count>=2048)throw new IllegalArgumentException("Telemetry bound exceeded.");
        String[] f=line.split(",",-1);
        if(f.length!=7+model.inputs()+model.outputs()||!f[0].equals("ZEWAI-T1")
                ||!f[1].equals(model.sha256())||unsigned(f[2],2047)!=count)
            throw new IllegalArgumentException("Unexpected telemetry identity, shape or sequence.");
        long rate=unsigned(f[3],0xffffffffL),cycles=unsigned(f[4],0xffffffffL);
        if(rate==0||!List.of("infer","pipeline").contains(f[5])||(count>0&&(rate!=hz||!f[5].equals(scope))))
            throw new IllegalArgumentException("Invalid or changed clock/timing scope.");
        int[] x=new int[model.inputs()],scores=new int[model.outputs()];
        for(int i=0;i<x.length;i++)x[i]=(int)unsigned(f[6+i],127);
        int index=(int)unsigned(f[6+x.length],model.outputs()-1);
        for(int i=0;i<scores.length;i++){
            String v=f[7+x.length+i];
            if(!v.matches("-?(0|[1-9][0-9]{0,6})"))throw new IllegalArgumentException("Invalid score.");
            scores[i]=Integer.parseInt(v);
            if(Math.abs(scores[i])>1_100_000)throw new IllegalArgumentException("Score exceeds model bound.");
        }
        var expected=model.infer(x);
        boolean match=index==expected.index()&&Arrays.equals(scores,expected.scores());
        hz=rate;scope=f[5];min=Math.min(min,cycles);max=Math.max(max,cycles);total+=cycles;
        if(!match)mismatches++;
        if(history.size()==120)history.removeFirst();
        history.addLast(new Point(count,cycles,hz,scope,model.labels()[index],match));count++;
    }
    public synchronized Snapshot snapshot(){
        return new Snapshot(count,mismatches,count==0?0:min,count==0?0:(double)total/count,max,hz,
                scope==null?"waiting":scope,List.copyOf(history));
    }
    public void listen(int port,int samples,int timeout,BooleanSupplier cancelled)throws IOException{
        if(port<1024||port>65535||samples<1||samples>2048||timeout<1||timeout>120||snapshot().samples()!=0)
            throw new IllegalArgumentException("Invalid target monitoring session.");
        try(var socket=new DatagramSocket(null)){
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),port));
            receive(socket,samples,timeout,cancelled);
        }
    }
    void receive(DatagramSocket socket,int samples,int timeout,BooleanSupplier cancelled)throws IOException{
        if(!socket.isBound()||!socket.getLocalAddress().isLoopbackAddress())
            throw new IllegalArgumentException("Local telemetry only.");
        socket.setSoTimeout(200);
        long begin=System.nanoTime();
        while(snapshot().samples()<samples){
            if(cancelled.getAsBoolean())throw new CancellationException("Monitoring cancelled.");
            if(System.nanoTime()-begin>=timeout*1_000_000_000L)throw new IOException("Target telemetry timed out.");
            byte[] bytes=new byte[513];var packet=new DatagramPacket(bytes,bytes.length);
            try{socket.receive(packet);}catch(SocketTimeoutException ignored){continue;}
            if(cancelled.getAsBoolean())throw new CancellationException("Monitoring cancelled.");
            if(System.nanoTime()-begin>=timeout*1_000_000_000L)throw new IOException("Target telemetry timed out.");
            if(!packet.getAddress().isLoopbackAddress()||packet.getLength()>512)throw new IOException("Invalid telemetry packet.");
            accept(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes,0,packet.getLength())).toString());
        }
    }

    /** Reusable instrumentation; call after timing, with exact model-input features. */
    public static String header(AiIntegerModel model){
        return """
                /* SPDX-License-Identifier: Apache-2.0 */
                #ifndef ZEW_AI_TELEMETRY_H
                #define ZEW_AI_TELEMETRY_H
                #include <zephyr/sys/printk.h>
                #include "zew_ai_model.h"
                /* Call from a single thread with exclusive console framing.
                 * cycles: observed unsigned delta, hz: cycle-counter frequency.
                 * pipeline != 0 means timing included preprocessing.
                 * Call outside the measured interval. No device control.
                 */
                static inline void zew_ai_emit(unsigned int seq,uint32_t hz,uint32_t cycles,
                        int pipeline,const uint8_t features[ZEW_AI_INPUTS],int index,
                        const int32_t scores[ZEW_AI_OUTPUTS])
                {
                    if(hz==0U||features==NULL||scores==NULL||index<0||index>=ZEW_AI_OUTPUTS)return;
                    printk("ZEWAI-T1,%s,%u,%u,%u,%s","%s",seq,(unsigned int)hz,
                           (unsigned int)cycles,pipeline?"pipeline":"infer");
                    for(size_t j=0;j<ZEW_AI_INPUTS;++j)printk(",%u",(unsigned int)features[j]);
                    printk(",%d",index);
                    for(size_t j=0;j<ZEW_AI_OUTPUTS;++j)printk(",%d",(int)scores[j]);
                    printk("\\n");
                }
                #endif
                """.replace("\"%s\",seq","\""+model.sha256()+"\",seq");
    }
}
