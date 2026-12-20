// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Arrays;

/** One bounded live session. Host elapsed times are not target cycle measurements. */
public final class AiInferenceMonitor {
    public record Point(long timestampUs, int raw, int processed, String predicted, long hostNanos) {}
    public record Snapshot(int samples, String latestClass, List<Integer> scores, List<String> labels,
                           List<Integer> counts, long minNanos, long meanNanos, long maxNanos,
                           List<Point> history) {}
    private final AiIntegerModel model;
    private final AiSignalPipeline.State pipeline;
    private final int feature;
    private final int[] counts;
    private final ArrayDeque<Point> history=new ArrayDeque<>();
    private int samples;
    private long min=Long.MAX_VALUE,max,total,previous=-1;
    private String session;
    private AiIntegerModel.Result latest;

    public AiInferenceMonitor(AiIntegerModel model,AiSignalPipeline.Config config,int feature) {
        if(model.inputs()!=config.inputs()||feature<0||feature>=config.inputs())
            throw new IllegalArgumentException("Monitor shape or feature differs.");
        this.model=model;this.pipeline=new AiSignalPipeline.State(config);this.feature=feature;
        counts=new int[model.outputs()];
    }
    public synchronized void accept(AiDataset.Sample sample) {
        if(samples>=AiDataset.MAX_ROWS||sample.timeUs()<=previous
                ||(session!=null&&!session.equals(sample.session())))
            throw new IllegalArgumentException("Monitor requires one ordered bounded session.");
        int[] raw=sample.features();
        int[] processed=pipeline.apply(raw);
        long begin=System.nanoTime();
        latest=model.infer(processed);
        long elapsed=Math.max(0,System.nanoTime()-begin);
        min=Math.min(min,elapsed);max=Math.max(max,elapsed);total+=elapsed;
        counts[latest.index()]++;samples++;previous=sample.timeUs();session=sample.session();
        if(history.size()==120)history.removeFirst();
        history.addLast(new Point(previous,raw[feature],processed[feature],latest.label(),elapsed));
    }
    public synchronized Snapshot snapshot() {
        return new Snapshot(samples,latest==null?"Waiting":latest.label(),
                latest==null?List.of():Arrays.stream(latest.scores()).boxed().toList(),
                List.of(model.labels()),Arrays.stream(counts).boxed().toList(),
                samples==0?0:min,samples==0?0:total/samples,max,List.copyOf(history));
    }
}
