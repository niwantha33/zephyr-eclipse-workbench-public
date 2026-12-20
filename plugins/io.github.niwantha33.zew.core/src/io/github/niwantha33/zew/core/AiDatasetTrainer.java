// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Train a floating readout on fixed integer ReLU features, then quantize it with one common scale. */
public final class AiDatasetTrainer {
    private AiDatasetTrainer() {}
    public enum Polarity { BOTH, RISING, FALLING }
    /** Fixed hinge feature layer; the readout alone is trained. */
    public record Design(int threshold, Polarity polarity) {
        public Design {
            if (threshold < 0 || threshold > 127 || polarity == null)
                throw new IllegalArgumentException("Invalid hidden layer design.");
        }
        public int units(int inputs) { return inputs * (polarity == Polarity.BOTH ? 2 : 1); }
        public int[] weights(int inputs) {
            int[] w = new int[units(inputs)*inputs];
            for (int i=0;i<units(inputs);i++) {
                boolean rising=polarity==Polarity.RISING || (polarity==Polarity.BOTH && i%2==0);
                w[i*inputs+(polarity==Polarity.BOTH?i/2:i)]=rising?1:-1;
            }
            return w;
        }
        public int[] biases(int inputs) {
            int[] b=new int[units(inputs)];
            for(int i=0;i<b.length;i++){
                boolean rising=polarity==Polarity.RISING || (polarity==Polarity.BOTH && i%2==0);
                b[i]=rising?-threshold:threshold;
            }
            return b;
        }
        public int[] features(int[] x) {
            int[] h=new int[units(x.length)];
            for(int i=0;i<h.length;i++){
                boolean rising=polarity==Polarity.RISING || (polarity==Polarity.BOTH && i%2==0);
                int v=x[polarity==Polarity.BOTH?i/2:i];
                h[i]=Math.max(0,rising?v-threshold:threshold-v)/8;
            }
            return h;
        }
    }
    public record Epoch(int number, int mistakes, int trainCorrect, int trainTotal,
                        int validationCorrect, int validationTotal) {}
    public record Result(AiIntegerModel model, String modelText, String datasetSha256,
                         double scale, int epochs, int trainRows, int floatTrainCorrect,
                         int floatValidationCorrect, AiDataset.Replay quantizedTrain,
                         AiDataset.Replay quantizedValidation, double maxValidationLogitError, Design design, List<Epoch> history, String algorithm, String details) {
        public Result { history = List.copyOf(history); }
        public String report() {
            return String.format(Locale.ROOT,
                    "dataset_sha256=%s\nmodel_sha256=%s\nalgorithm=%s\n"
                    + "epochs=%d\nquantization_scale=%.17g\ntrain_float=%d/%d\ntrain_int=%d/%d\n"
                    + "validation_float=%d/%d\nvalidation_int=%d/%d\n"
                    + "max_validation_logit_error=%.9g\nlabels=%s\nvalidation_confusion=%s\n"
                    + "status=HOST_DATASET_EVIDENCE_ONLY\n",
                    datasetSha256, model.sha256(), algorithm, epochs, scale, floatTrainCorrect, trainRows,
                    quantizedTrain.correct(), quantizedTrain.total(), floatValidationCorrect,
                    quantizedValidation.total(), quantizedValidation.correct(), quantizedValidation.total(),
                    maxValidationLogitError, quantizedValidation.labels(), quantizedValidation.confusion())
                    + "design="+design+"\n"+"epoch_history="+history+"\n"+details+"\n";
        }
    }

    public static Result train(AiDataset data, int epochs, BooleanSupplier cancelled) throws IOException {
        return train(data,epochs,new Design(64,Polarity.BOTH),cancelled);
    }

    public static Result train(AiDataset data, int epochs, Design design, BooleanSupplier cancelled) throws IOException {
        if (epochs < 1 || epochs > 40) throw new IllegalArgumentException("Epochs must be 1..40.");
        var labels = data.labels();
        int n = data.inputs(), h = design.units(n), k = labels.size();
        if (k < 2 || k > 8) throw new IllegalArgumentException("Training requires 2..8 classes.");
        List<AiDataset.Sample> train = new ArrayList<>(), validation = new ArrayList<>();
        var trainLabels = new HashSet<String>();
        var validationLabels = new HashSet<String>();
        for (var row : data.rows()) {
            if (row.split().equals("train")) {
                train.add(row); trainLabels.add(row.label());
            } else {
                validation.add(row); validationLabels.add(row.label());
            }
        }
        if (!trainLabels.containsAll(labels) || !validationLabels.containsAll(labels))
            throw new IllegalArgumentException("Each class needs separate training and validation sessions.");
        double[][] weights = new double[k][h];
        double[] bias = new double[k];
        Random random = new Random(731L);
        List<Epoch> history = new ArrayList<>();
        // Only the training set drives optimization. Validation never tunes the model.
        for (int epoch = 0; epoch < epochs; epoch++) {
            int mistakes = 0;
            java.util.Collections.shuffle(train, random);
            for (var row : train) {
                if (cancelled.getAsBoolean()) throw new CancellationException("Training cancelled.");
                int[] f = design.features(row.features());
                int target = labels.indexOf(row.label());
                int guess = argmax(scores(weights, bias, f));
                if (guess == target) continue;
                mistakes++;
                for (int j = 0; j < h; j++) {
                    double update = 0.05 * f[j] / 15.0;
                    weights[target][j] += update; weights[guess][j] -= update;
                }
                bias[target] += 0.05; bias[guess] -= 0.05;
            }
            history.add(new Epoch(epoch+1,mistakes,
                    correct(train,labels,design,weights,bias,cancelled),train.size(),
                    correct(validation,labels,design,weights,bias,cancelled),validation.size()));
        }
        double maxW = 0, maxB = 0;
        for (double[] row : weights) for (double w : row) maxW = Math.max(maxW, Math.abs(w));
        for (double b : bias) maxB = Math.max(maxB, Math.abs(b));
        // One positive multiplier for all logits; preserve inter-class comparison.
        double scale = Math.min(maxW == 0 ? Double.POSITIVE_INFINITY : 127.0 / maxW,
                                maxB == 0 ? Double.POSITIVE_INFINITY : 1000000.0 / maxB);
        if (!Double.isFinite(scale)) scale = 1.0;
        int[] w1 = design.weights(n), b1 = design.biases(n), w2 = new int[k*h], b2 = new int[k];
        for (int i = 0; i < k; i++) {
            b2[i] = (int)Math.round(bias[i]*scale);
            for (int j = 0; j < h; j++) w2[i*h+j] = (int)Math.round(weights[i][j]*scale);
        }
        String text = "ZEW-AI-1\nshape="+n+","+h+","+k+"\nlabels="+String.join(",",labels)
                +"\nw1="+AiDataset.csv(w1)+"\nb1="+AiDataset.csv(b1)
                +"\nw2="+AiDataset.csv(w2)+"\nb2="+AiDataset.csv(b2)+"\n";
        AiIntegerModel model = AiIntegerModel.parse(text.getBytes(StandardCharsets.UTF_8));
        int floatTrain = 0, floatValidation = 0;
        double maxError = 0;
        for (var row : train)
            if (argmax(scores(weights,bias,design.features(row.features()))) == labels.indexOf(row.label())) floatTrain++;
        for (var row : validation) {
            if (cancelled.getAsBoolean()) throw new CancellationException("Training cancelled.");
            double[] f = scores(weights,bias,design.features(row.features()));
            if (argmax(f) == labels.indexOf(row.label())) floatValidation++;
            int[] q = model.infer(row.features()).scores();
            for (int i = 0; i < k; i++) maxError = Math.max(maxError, Math.abs(q[i]/scale-f[i]));
        }
        return new Result(model,text,data.sha256(),scale,epochs,train.size(),floatTrain,floatValidation,
                data.replay(model,"train"),data.replay(model,"validation"),maxError,design,history,"fixed-relu-multiclass-perceptron-v1","");
    }

    private static int correct(List<AiDataset.Sample> rows,List<String> labels,Design design,
                               double[][] weights,double[] bias,BooleanSupplier cancelled) {
        int count=0;
        for(var row:rows) {
            if(cancelled.getAsBoolean())throw new CancellationException("Training cancelled.");
            if(argmax(scores(weights,bias,design.features(row.features())))==labels.indexOf(row.label()))count++;
        }
        return count;
    }
    private static double[] scores(double[][] w,double[] b,int[] h) {
        double[] result = b.clone();
        for (int i = 0; i < result.length; i++)
            for (int j = 0; j < h.length; j++) result[i] += w[i][j]*h[j];
        return result;
    }
    private static int argmax(double[] scores) {
        int index = 0;
        for (int i = 1; i < scores.length; i++) if (scores[i] > scores[index]) index = i;
        return index;
    }
}
