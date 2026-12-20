// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Arrays;

/** Bounded normalized-feature preprocessing, with separate state per recording session. */
public final class AiSignalPipeline {
    private AiSignalPipeline() {}

    public record Config(int inputs, int gainPercent, int offset, int window) {
        public Config {
            if (inputs < 1 || inputs > 16 || gainPercent < 0 || gainPercent > 400
                    || offset < -127 || offset > 127 || window < 1 || window > 16)
                throw new IllegalArgumentException("Invalid preprocessing settings.");
        }
        public String recipe() {
            return "schema=1\ninputs="+inputs+"\ngain_percent="+gainPercent
                    +"\noffset="+offset+"\nwindow="+window
                    +"\norder=gain_round_then_offset_clamp_then_trailing_mean_floor\nreset=per_session\n";
        }
        public String header() {
            return """
                    /* SPDX-License-Identifier: Apache-2.0 */
                    /* Generated preprocessing: reset state at the start of each recording. */
                    #ifndef ZEW_AI_PREPROCESS_H
                    #define ZEW_AI_PREPROCESS_H
                    #include <stdint.h>
                    #include <stddef.h>
                    enum { ZEW_PRE_INPUTS = %d, ZEW_PRE_WINDOW = %d };
                    struct zew_pre_state {
                        uint8_t ring[ZEW_PRE_WINDOW][ZEW_PRE_INPUTS];
                        uint16_t sum[ZEW_PRE_INPUTS];
                        unsigned int next, count;
                    };
                    static inline void zew_pre_reset(struct zew_pre_state *s)
                    {
                        if (s != NULL) {
                            const struct zew_pre_state zero = {0};
                            *s = zero;
                        }
                    }
                    /* Initialize state with reset. Correctly sized buffers required. */
                    static inline int zew_pre_apply(struct zew_pre_state *s,
                          const uint8_t in[ZEW_PRE_INPUTS], uint8_t out[ZEW_PRE_INPUTS])
                    {
                        if (s == NULL || in == NULL || out == NULL ||
                            s->next >= ZEW_PRE_WINDOW || s->count > ZEW_PRE_WINDOW) return -1;
                        for (size_t j = 0; j < ZEW_PRE_INPUTS; ++j)
                            if (in[j] > 127U) return -1;
                        if (s->count < ZEW_PRE_WINDOW) ++s->count;
                        for (size_t j = 0; j < ZEW_PRE_INPUTS; ++j) {
                            int32_t v = ((int32_t)in[j] * %d + 50) / 100 + (%d);
                            if (v < 0) v = 0;
                            if (v > 127) v = 127;
                            s->sum[j] = (uint16_t)((int32_t)s->sum[j] - s->ring[s->next][j] + v);
                            s->ring[s->next][j] = (uint8_t)v;
                            out[j] = (uint8_t)(s->sum[j] / s->count);
                        }
                        s->next = (s->next + 1U) %% ZEW_PRE_WINDOW;
                        return 0;
                    }
                    #endif
                    """.formatted(inputs, window, gainPercent, offset);
        }
        public void exportHeader(Path path) throws IOException {
            Files.writeString(path,header(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        }
    }

    public static final class State {
        private final Config config;
        private final int[][] ring;
        private final int[] sums;
        private int next,count;
        public State(Config config) {
            this.config=config;
            ring=new int[config.window()][config.inputs()];
            sums=new int[config.inputs()];
        }
        public int[] apply(int[] input) {
            if(input==null||input.length!=config.inputs()||Arrays.stream(input).anyMatch(x->x<0||x>127))
                throw new IllegalArgumentException("Invalid normalized feature vector.");
            if(count<config.window())count++;
            int[] output=new int[input.length];
            for(int i=0;i<input.length;i++){
                int v=Math.max(0,Math.min(127,(input[i]*config.gainPercent()+50)/100+config.offset()));
                sums[i]+=v-ring[next][i];
                ring[next][i]=v;
                output[i]=sums[i]/count;
            }
            next=(next+1)%config.window();
            return output;
        }
        public void reset(){
            for(int[] row:ring)Arrays.fill(row,0);
            Arrays.fill(sums,0);next=0;count=0;
        }
    }

    public static AiDataset apply(AiDataset data,Config config)throws IOException{
        if(data.inputs()!=config.inputs())throw new IllegalArgumentException("Dataset shape differs from preprocessing.");
        var states=new HashMap<String,State>();
        StringBuilder out=new StringBuilder(AiDataset.header(data.inputs())).append('\n');
        for(var row:data.rows()){
            int[] x=states.computeIfAbsent(row.session(),s->new State(config)).apply(row.features());
            out.append(row.session()).append(',').append(row.split()).append(',').append(row.timeUs())
                .append(',').append(row.label()).append(',').append(AiDataset.csv(x)).append('\n');
        }
        return AiDataset.parse(out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
