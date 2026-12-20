/* SPDX-License-Identifier: Apache-2.0 */
#include <zephyr/kernel.h>
#include <zephyr/device.h>
#include <zephyr/devicetree.h>
#include <zephyr/drivers/sensor.h>
#include <zephyr/sys/printk.h>
#include <stdint.h>

#if !DT_NODE_HAS_STATUS(DT_ALIAS(accel0), okay)
#error "Select a board with an enabled accel0 alias and supported accelerometer driver."
#endif

/* Explicit example scale: [-20,+20] m/s^2 maps to [0,127].
 * Clipping is intentional; use the same preprocessing in training and inference.
 */
static unsigned int feature(const struct sensor_value *v)
{
    int64_t micro = (int64_t)v->val1 * 1000000LL + v->val2;
    if (micro <= -20000000LL) return 0U;
    if (micro >= 20000000LL) return 127U;
    return (unsigned int)(((micro + 20000000LL) * 127LL + 20000000LL) / 40000000LL);
}

int main(void)
{
    const struct device *accel = DEVICE_DT_GET(DT_ALIAS(accel0));
    if (!device_is_ready(accel)) {
        printk("AI_SENSOR_ERROR device not ready\n");
        return 1;
    }
    printk("AI_SENSOR_READY features=3 samples=100 period_ms=100\n");
    /* Give the owner time to start the explicitly selected console bridge. */
    k_sleep(K_SECONDS(5));
    for (unsigned int seq = 0; seq < 100U; ++seq) {
        struct sensor_value xyz[3];
        if (sensor_sample_fetch(accel) != 0 ||
            sensor_channel_get(accel, SENSOR_CHAN_ACCEL_XYZ, xyz) != 0) {
            printk("AI_SENSOR_ERROR sample=%u\n", seq);
            return 1;
        }
        unsigned long long timestamp = (unsigned long long)k_uptime_get() * 1000ULL;
        printk("ZEWAI1,%u,%llu,%u,%u,%u\n", seq, timestamp,
               feature(&xyz[0]), feature(&xyz[1]), feature(&xyz[2]));
        k_sleep(K_MSEC(100));
    }
    printk("AI_SENSOR_COMPLETE samples=100\n");
    return 0;
}
