// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;

/** Original fixed 32-point radix-2 integer FFT. Rectangular window, no allocation on target. */
public final class AiDspFeatures {
    public static final int N=32, FEATURES=4;
    private static final int[] COS={32768,32138,30274,27246,23170,18205,12540,6393,0,-6393,-12540,-18205,-23170,-27246,-30274,-32138}, SIN={0,-6393,-12540,-18205,-23170,-27246,-30274,-32138,-32768,-32138,-30274,-27246,-23170,-18205,-12540,-6393};
    private AiDspFeatures(){}

    public record Spectrum(int[] features,long[] power) {
        public Spectrum {features=features.clone();power=power.clone();}
        @Override public int[] features(){return features.clone();}
        @Override public long[] power(){return power.clone();}
    }
    public static Spectrum extract(int[] samples) {
        if(samples==null||samples.length!=N)throw new IllegalArgumentException("Exactly 32 samples required.");
        int[] re=new int[N],im=new int[N];
        int sum=0;
        for(int i=0;i<N;i++){
            int x=samples[i];
            if(x< -127||x>127)throw new IllegalArgumentException("Samples must be signed normalized -127..127.");
            re[Integer.reverse(i)>>>27]=x;sum+=x*x;
        }
        for(int len=2;len<=N;len*=2)for(int base=0;base<N;base+=len)
            for(int j=0;j<len/2;j++){
                int a=base+j,b=a+len/2,k=j*N/len;
                int tr=(re[b]*COS[k]-im[b]*SIN[k])/32768;
                int ti=(re[b]*SIN[k]+im[b]*COS[k])/32768;
                re[b]=re[a]-tr;im[b]=im[a]-ti;re[a]+=tr;im[a]+=ti;
            }
        int rms=0;
        while((rms+1)*(rms+1)*N<=sum)rms++;
        long[] power=new long[17],bands=new long[3];
        for(int k=0;k<=16;k++){
            power[k]=(long)re[k]*re[k]+(long)im[k]*im[k];
            if(k>0)bands[k<=3?0:k<=7?1:2]+=power[k]*(k==16?1:2);
        }
        int[] features={rms,0,0,0};
        long full=(long)N*N*127*127;
        for(int i=0;i<3;i++)features[i+1]=(int)Math.min(127,(127*bands[i]+full/2)/full);
        return new Spectrum(features,power);
    }

    public record Imported(AiDataset dataset,long periodUs,int windows,String waveformSha256,Spectrum firstSpectrum,int[] firstWindow) {
        public Imported {firstWindow=firstWindow.clone();}
        @Override public int[] firstWindow(){return firstWindow.clone();}
    }
    public static Imported importWaveform(Path file,long periodUs)throws IOException {
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||periodUs<1||periodUs>10_000_000)
            throw new IllegalArgumentException("Select a regular waveform and a positive sample period <= 10 s.");
        byte[] raw;
        try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){raw=stream.readNBytes(1048577);}
        if(raw.length>1048576)throw new IllegalArgumentException("Waveform exceeds 1 MiB.");
        String[] lines=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString()
                .replace("\r\n","\n").split("\n",-1);
        int end=lines.length-(lines[lines.length-1].isEmpty()?1:0);
        if(!lines[0].equals("session,split,timestamp_us,label,sample")||end<=1||end>16385)
            throw new IllegalArgumentException("Invalid waveform CSV or sample count.");
        StringBuilder out=new StringBuilder(AiDataset.header(FEATURES)).append('\n');
        String session=null,split=null,label=null;
        var completed=new HashSet<String>();
        long previous=-1;
        int count=0,windows=0;
        int[] samples=new int[N];
        Spectrum first=null;
        int[] firstWindow=null;
        for(int i=1;i<end;i++){
            String[] f=lines[i].split(",",-1);
            if(f.length!=5||!AiDataset.identifier(f[0])||!AiDataset.identifier(f[3])
                    ||!java.util.List.of("train","validation").contains(f[1])
                    ||!f[2].matches("0|[1-9][0-9]{0,17}")||!f[4].matches("-?(0|[1-9][0-9]{0,2})"))
                throw new IllegalArgumentException("Invalid waveform row "+i);
            long timestamp=Long.parseLong(f[2]);
            int value=Integer.parseInt(f[4]);
            if(value< -127||value>127)throw new IllegalArgumentException("Waveform sample out of range.");
            if(!f[0].equals(session)){
                if(count!=0||!completed.add(f[0]))throw new IllegalArgumentException("Incomplete or repeated session.");
                session=f[0];split=f[1];label=f[3];previous=-1;
            }
            if(!split.equals(f[1])||!label.equals(f[3])||(previous>=0&&timestamp-previous!=periodUs))
                throw new IllegalArgumentException("Session labels/split must be constant and timestamps uniformly spaced.");
            previous=timestamp;samples[count++]=value;
            if(count==N){
                Spectrum spectrum=extract(samples);
                if(first==null){first=spectrum;firstWindow=samples.clone();}
                out.append(session).append(',').append(split).append(',').append(timestamp).append(',').append(label)
                        .append(',').append(AiDataset.csv(spectrum.features())).append('\n');
                count=0;windows++;
            }
        }
        if(count!=0)throw new IllegalArgumentException("Trailing incomplete window.");
        try {
            String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(raw));
            return new Imported(AiDataset.parse(out.toString().getBytes(StandardCharsets.UTF_8)),periodUs,windows,hash,first,firstWindow);
        } catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }

    public static String header(){
        return """
                /* SPDX-License-Identifier: Apache-2.0 */
                #ifndef ZEW_AI_DSP_H
                #define ZEW_AI_DSP_H
                #include <stdint.h>
                #include <stddef.h>
                enum { ZEW_DSP_N=32, ZEW_DSP_FEATURES=4 };
                static const int32_t zew_dsp_cos[16]={%s};
                static const int32_t zew_dsp_sin[16]={%s};
                /* Correctly sized buffers; reject invalid samples before output mutation.
                 * Stack work arrays: 2 x 32 int32 plus three int64 accumulators.
                 */
                static inline int zew_dsp_extract(const int8_t input[32],uint8_t output[4])
                {
                    int32_t re[32]={0},im[32]={0},sum=0;
                    int64_t bands[3]={0};
                    if(input==NULL||output==NULL)return -1;
                    for(unsigned int i=0;i<32U;++i){
                        int32_t x=input[i];
                        if(x< -127)return -1;
                        unsigned int rev=0,t=i;
                        for(unsigned int j=0;j<5U;++j){rev=(rev<<1)|(t&1U);t>>=1;}
                        re[rev]=x;sum+=x*x;
                    }
                    for(unsigned int len=2;len<=32U;len*=2U)
                        for(unsigned int base=0;base<32U;base+=len)
                            for(unsigned int j=0;j<len/2U;++j){
                                unsigned int a=base+j,b=a+len/2U,k=j*32U/len;
                                int32_t tr=(re[b]*zew_dsp_cos[k]-im[b]*zew_dsp_sin[k])/32768;
                                int32_t ti=(re[b]*zew_dsp_sin[k]+im[b]*zew_dsp_cos[k])/32768;
                                re[b]=re[a]-tr;im[b]=im[a]-ti;re[a]+=tr;im[a]+=ti;
                            }
                    int32_t rms=0;
                    while((rms+1)*(rms+1)*32<=sum)++rms;
                    for(unsigned int k=1;k<=16U;++k){
                        int64_t p=(int64_t)re[k]*re[k]+(int64_t)im[k]*im[k];
                        bands[k<=3U?0:k<=7U?1:2]+=p*(k==16U?1:2);
                    }
                    output[0]=(uint8_t)rms;
                    const int64_t full=32LL*32LL*127LL*127LL;
                    for(unsigned int i=0;i<3U;++i){
                        int64_t v=(127*bands[i]+full/2)/full;
                        output[i+1U]=(uint8_t)(v>127?127:v);
                    }
                    return 0;
                }
                #endif
                """.formatted(AiDataset.csv(COS),AiDataset.csv(SIN));
    }
    public static void exportHeader(Path path)throws IOException {
        Files.writeString(path,header(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    }
}
