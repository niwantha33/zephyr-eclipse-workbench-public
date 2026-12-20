/* SPDX-License-Identifier: Apache-2.0 */
#include "inference.h"
#include "model.h"
#include <stddef.h>

int ai_infer(const uint8_t input[AI_INPUTS], int32_t scores[AI_CLASSES])
{
    uint8_t hidden[AI_HIDDEN];
    int32_t logits[AI_CLASSES];
    int best = 0;

    if (input == NULL || scores == NULL) {
        return AI_INVALID;
    }
    for (size_t i = 0; i < AI_INPUTS; ++i) {
        if (input[i] > 127U) {
            return AI_INVALID;
        }
    }
    for (size_t i = 0; i < AI_HIDDEN; ++i) {
        int32_t acc = ai_b1[i];
        for (size_t j = 0; j < AI_INPUTS; ++j) {
            acc += (int32_t)ai_w1[i][j] * (int32_t)input[j];
        }
        if (acc < 0) {
            acc = 0;
        } else if (acc > 127) {
            acc = 127;
        }
        hidden[i] = (uint8_t)(acc / 8);
    }
    for (size_t i = 0; i < AI_CLASSES; ++i) {
        int32_t acc = ai_b2[i];
        for (size_t j = 0; j < AI_HIDDEN; ++j) {
            acc += (int32_t)ai_w2[i][j] * (int32_t)hidden[j];
        }
        logits[i] = acc;
        if (logits[i] > logits[best]) {
            best = (int)i;
        }
    }
    for (size_t i = 0; i < AI_CLASSES; ++i) {
        scores[i] = logits[i];
    }
    return best;
}
