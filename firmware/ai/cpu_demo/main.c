/* SPDX-License-Identifier: Apache-2.0 */
#include <zephyr/kernel.h>
#include <zephyr/sys/printk.h>
#include "inference.h"

struct test_vector {
    uint8_t input[AI_INPUTS];
    int32_t scores[AI_CLASSES];
    int label;
};

static const struct test_vector vectors[] = {
    {{0, 0, 0, 0}, {9, 1, -10}, AI_IDLE},
    {{12, 14, 30, 20}, {3, 1, -4}, AI_IDLE},
    {{50, 50, 20, 10}, {-24, 19, 5}, AI_NORMAL},
    {{60, 65, 100, 10}, {-37, -25, 62}, AI_ANOMALY},
    {{60, 65, 30, 100}, {-37, -67, 104}, AI_ANOMALY},
    {{127, 127, 127, 127}, {-96, -140, 236}, AI_ANOMALY},
};

int main(void)
{
    uint32_t minimum = UINT32_MAX;
    uint32_t maximum = 0;
    uint64_t total = 0;
    unsigned int failures = 0;
    const unsigned int count = (unsigned int)(sizeof(vectors) / sizeof(vectors[0]));

    for (unsigned int i = 0; i < count; ++i) {
        int32_t scores[AI_CLASSES];
        uint32_t start = k_cycle_get_32();
        int label = ai_infer(vectors[i].input, scores);
        uint32_t cycles = k_cycle_get_32() - start;

        if (cycles < minimum) {
            minimum = cycles;
        }
        if (cycles > maximum) {
            maximum = cycles;
        }
        total += cycles;
        if (label != vectors[i].label || scores[0] != vectors[i].scores[0] ||
            scores[1] != vectors[i].scores[1] || scores[2] != vectors[i].scores[2]) {
            ++failures;
        }
        printk("AI vector=%u class=%d scores=%d,%d,%d cycles=%u\n",
               i, label, (int)scores[0], (int)scores[1], (int)scores[2],
               (unsigned int)cycles);
    }
    /* Includes cycle-counter overhead and any interrupt interference.
     * These are observed timings, not worst-case execution guarantees.
     */
    printk("AI cycles min=%u mean=%u max=%u\n", (unsigned int)minimum,
           (unsigned int)(total / count), (unsigned int)maximum);
    printk("AI_RESULT %s vectors=%u failures=%u\n", failures ? "FAIL" : "PASS",
           count, failures);
    return failures ? 1 : 0;
}
