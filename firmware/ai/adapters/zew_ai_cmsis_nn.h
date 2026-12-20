/* SPDX-License-Identifier: Apache-2.0 */
#ifndef ZEW_AI_CMSIS_NN_ADAPTER_H
#define ZEW_AI_CMSIS_NN_ADAPTER_H
/*
 * Experimental, opt-in adapter for the reviewed CMSIS-NN v5.0 API.
 * Include beside the generated zew_ai_model.h. Do not enable by default.
 * Only the first dense layer is accelerated; retain exact int32 logits.
 * Reference comparison is mandatory in this qualification adapter.
 */
#include "zew_ai_model.h"
#include <arm_nnfunctions.h>

static inline int zew_ai_infer_cmsis_checked(const uint8_t input[ZEW_AI_INPUTS],
                                             int32_t scores[ZEW_AI_OUTPUTS])
{
    int8_t x[ZEW_AI_INPUTS], h[ZEW_AI_HIDDEN];
    int32_t scratch[ZEW_AI_HIDDEN] = {0};
    int32_t expected[ZEW_AI_OUTPUTS], actual[ZEW_AI_OUTPUTS];
    int best = 0;
    if (input == NULL || scores == NULL) return -1;
    const int reference = zew_ai_infer(input, expected);
    if (reference < 0) return -1;
    for (size_t i = 0; i < ZEW_AI_INPUTS; ++i) x[i] = (int8_t)input[i];
    const cmsis_nn_dims in = {.n = 1, .h = 1, .w = 1, .c = ZEW_AI_INPUTS};
    const cmsis_nn_dims filter = {.n = ZEW_AI_INPUTS, .c = ZEW_AI_HIDDEN};
    const cmsis_nn_dims bias = {.c = ZEW_AI_HIDDEN};
    const cmsis_nn_dims out = {.n = 1, .c = ZEW_AI_HIDDEN};
    const cmsis_nn_fc_params params = {
        .input_offset = 0, .filter_offset = 0, .output_offset = 0,
        .activation = {.min = 0, .max = 127}
    };
    const cmsis_nn_per_tensor_quant_params quant = {.multiplier = 1073741824, .shift = 1};
    const int32_t needed = arm_fully_connected_s8_get_buffer_size(&filter);
    if (needed < 0 || (size_t)needed > sizeof(scratch)) return -1;
    cmsis_nn_context ctx = {.buf = needed ? scratch : NULL, .size = needed};
    if (needed && arm_vector_sum_s8(scratch, ZEW_AI_INPUTS, ZEW_AI_HIDDEN, zew_ai_w1)
            != ARM_CMSIS_NN_SUCCESS) return -1;
    const arm_cmsis_nn_status rc = arm_fully_connected_s8(
        &ctx, &params, &quant, &in, x, &filter, zew_ai_w1, &bias, zew_ai_b1, &out, h);
    /* Clear scratch regardless of result. No persistent accelerator state. */
    for (size_t i = 0; i < ZEW_AI_HIDDEN; ++i) scratch[i] = 0;
    if (rc != ARM_CMSIS_NN_SUCCESS) return -1;
    for (size_t i = 0; i < ZEW_AI_HIDDEN; ++i) {
        if (h[i] < 0) return -1;
        h[i] = (int8_t)(h[i] / 8);
    }
    for (size_t i = 0; i < ZEW_AI_OUTPUTS; ++i) {
        int32_t acc = zew_ai_b2[i];
        for (size_t j = 0; j < ZEW_AI_HIDDEN; ++j)
            acc += (int32_t)zew_ai_w2[i * ZEW_AI_HIDDEN + j] * h[j];
        actual[i] = acc;
        if (actual[i] != expected[i]) return -1;
        if (actual[i] > actual[best]) best = (int)i;
    }
    if (best != reference) return -1;
    for (size_t i = 0; i < ZEW_AI_OUTPUTS; ++i) scores[i] = actual[i];
    return best;
}
#endif
