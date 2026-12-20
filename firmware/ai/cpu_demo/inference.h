/* SPDX-License-Identifier: Apache-2.0 */
#ifndef ZEW_AI_INFERENCE_H
#define ZEW_AI_INFERENCE_H
#include <stdint.h>

enum { AI_INPUTS = 4, AI_HIDDEN = 6, AI_CLASSES = 3 };
enum { AI_IDLE = 0, AI_NORMAL = 1, AI_ANOMALY = 2, AI_INVALID = -1 };

/* Inputs are normalized synthetic features in [0,127].
 * Scores are uncalibrated integer logits, not probabilities.
 * Return -1 on invalid pointers/features; leave output unchanged.
 */
int ai_infer(const uint8_t input[AI_INPUTS], int32_t scores[AI_CLASSES]);

#endif
