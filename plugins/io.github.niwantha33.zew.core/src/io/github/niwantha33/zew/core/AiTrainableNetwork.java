// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Train both dense layers with quantized hidden forward pass and straight-through gradients. */
public final class AiTrainableNetwork {
    private AiTrainableNetwork(){}
    private static final double LR=0.02;
    private static final double HIDDEN_SCALE=4.0;

    private static final class Net {
        final int n,h,k;
        final double[][] a,w;
        final double[] b,c;
        Net(int n,int h,int k){
            this.n=n;this.h=h;this.k=k;
            a=new double[h][n];b=new double[h];w=new double[k][h];c=new double[k];
            Random rng=new Random(917);
            for(double[] row:a)for(int j=0;j<n;j++)row[j]=(rng.nextDouble()-0.5)*1.0;
            for(double[] row:w)for(int j=0;j<h;j++)row[j]=(rng.nextDouble()-0.5)*0.4;
        }
        int[] firstWeights(){
            int[] out=new int[n*h];
            for(int i=0;i<h;i++)for(int j=0;j<n;j++)out[i*n+j]=(int)Math.round(a[i][j]*HIDDEN_SCALE);
            return out;
        }
        int[] firstBias(int[] q){
            int[] out=new int[h];
            for(int i=0;i<h;i++){
                int sum=0;for(int j=0;j<n;j++)sum+=q[i*n+j];
                out[i]=(int)Math.round(64+127*b[i])-64*sum;
            }
            return out;
        }
        record Forward(int[] acc,double[] hidden,double[] logits){}
        Forward forward(int[] x){
            int[] q=firstWeights(),bias=firstBias(q),acc=bias.clone();
            double[] hidden=new double[h],logits=c.clone();
            for(int i=0;i<h;i++){
                for(int j=0;j<n;j++)acc[i]+=q[i*n+j]*x[j];
                hidden[i]=(Math.min(127,Math.max(0,acc[i]))/8)/15.0;
            }
            for(int i=0;i<k;i++)for(int j=0;j<h;j++)logits[i]+=w[i][j]*hidden[j];
            return new Forward(acc,hidden,logits);
        }
        int step(int[] x,int target){
            var f=forward(x);
            double[] error=f.logits().clone();
            int prediction=argmax(error);
            double max=error[prediction],sum=0;
            for(int i=0;i<k;i++){error[i]=Math.exp(error[i]-max);sum+=error[i];}
            for(int i=0;i<k;i++)error[i]=error[i]/sum-(i==target?1:0);
            double[] back=new double[h];
            for(int j=0;j<h;j++)for(int i=0;i<k;i++)back[j]+=error[i]*w[i][j];
            for(int j=0;j<h;j++){
                if(f.acc()[j]<=0||f.acc()[j]>=127)continue;
                // STE for quantization and integer truncation, true clamp derivative.
                double g=back[j]/120.0;
                for(int i=0;i<n;i++)a[j][i]=clip(a[j][i]-LR*g*HIDDEN_SCALE*(x[i]-64),8);
                b[j]=clip(b[j]-LR*g*127,8);
            }
            for(int i=0;i<k;i++){
                for(int j=0;j<h;j++)w[i][j]=clip(w[i][j]-LR*error[i]*f.hidden()[j],32);
                c[i]=clip(c[i]-LR*error[i],32);
            }
            return prediction==target?0:1;
        }
    }
    private static double clip(double x,double limit){return Math.max(-limit,Math.min(limit,x));}
    private static int argmax(double[] values){
        int best=0;for(int i=1;i<values.length;i++)if(values[i]>values[best])best=i;
        return best;
    }
    private static void check(BooleanSupplier cancelled){
        if(cancelled.getAsBoolean())throw new CancellationException("Training cancelled.");
    }
    private static int correct(Net net,List<AiDataset.Sample> rows,List<String> labels,BooleanSupplier cancelled){
        int result=0;
        for(var row:rows){check(cancelled);if(argmax(net.forward(row.features()).logits())==labels.indexOf(row.label()))result++;}
        return result;
    }
    public static AiDatasetTrainer.Result train(AiDataset data,int hidden,int epochs,BooleanSupplier cancelled)throws IOException{
        var labels=data.labels();
        if(hidden<1||hidden>32||epochs<1||epochs>100||labels.size()<2||labels.size()>8)
            throw new IllegalArgumentException("Trainable network requires 1..32 hidden units, 1..100 epochs, 2..8 classes.");
        var train=new ArrayList<AiDataset.Sample>();var validation=new ArrayList<AiDataset.Sample>();
        for(var row:data.rows())(row.split().equals("train")?train:validation).add(row);
        for(String label:labels)
            if(train.stream().noneMatch(r->r.label().equals(label))||validation.stream().noneMatch(r->r.label().equals(label)))
                throw new IllegalArgumentException("Each class needs separate train and validation sessions.");
        Net net=new Net(data.inputs(),hidden,labels.size());
        int[] initial=net.firstWeights(),initialBias=net.firstBias(initial);
        var history=new ArrayList<AiDatasetTrainer.Epoch>();
        Random shuffle=new Random(731);
        for(int epoch=0;epoch<epochs;epoch++){
            java.util.Collections.shuffle(train,shuffle);
            int mistakes=0;
            for(var row:train){check(cancelled);mistakes+=net.step(row.features(),labels.indexOf(row.label()));}
            history.add(new AiDatasetTrainer.Epoch(epoch+1,mistakes,correct(net,train,labels,cancelled),train.size(),
                    correct(net,validation,labels,cancelled),validation.size()));
        }
        int[] w1=net.firstWeights(),b1=net.firstBias(w1),w2=new int[net.k*hidden],b2=new int[net.k];
        double maxW=0,maxB=0;
        for(double[] row:net.w)for(double v:row)maxW=Math.max(maxW,Math.abs(v));
        for(double v:net.c)maxB=Math.max(maxB,Math.abs(v));
        // Real output = W*h/15 + c, so use integer W*S and bias*15*S.
        double scale=Math.min(maxW==0?Double.POSITIVE_INFINITY:127/maxW,
                              maxB==0?Double.POSITIVE_INFINITY:1000000/(15*maxB));
        if(!Double.isFinite(scale))scale=1;
        for(int i=0;i<net.k;i++){
            b2[i]=(int)Math.round(net.c[i]*15*scale);
            for(int j=0;j<hidden;j++)w2[i*hidden+j]=(int)Math.round(net.w[i][j]*scale);
        }
        String text="ZEW-AI-1\nshape="+net.n+","+hidden+","+net.k+"\nlabels="+String.join(",",labels)
            +"\nw1="+AiDataset.csv(w1)+"\nb1="+AiDataset.csv(b1)+"\nw2="+AiDataset.csv(w2)+"\nb2="+AiDataset.csv(b2)+"\n";
        var model=AiIntegerModel.parse(text.getBytes(StandardCharsets.UTF_8));
        double error=0;
        for(var row:validation){
            check(cancelled);double[] logits=net.forward(row.features()).logits();
            int[] q=model.infer(row.features()).scores();
            for(int i=0;i<q.length;i++)error=Math.max(error,Math.abs(q[i]/(15*scale)-logits[i]));
        }
        int changed=0;
        for(int i=0;i<w1.length;i++)if(w1[i]!=initial[i])changed++;
        for(int i=0;i<b1.length;i++)if(b1[i]!=initialBias[i])changed++;
        var last=history.get(history.size()-1);
        String details="hidden_forward=integer_exact_ste\noutput_training=softmax_cross_entropy_sgd"
                +"\nlearning_rate="+LR+"\nfirst_layer_quantized_parameters_changed="+changed
                +"\noutput_logit_scale="+(15*scale)+"\n";
        return new AiDatasetTrainer.Result(model,text,data.sha256(),15*scale,epochs,train.size(),
                last.trainCorrect(),last.validationCorrect(),data.replay(model,"train"),
                data.replay(model,"validation"),error,null,history,"trainable-dense-qat-ste-v1",details);
    }
}
