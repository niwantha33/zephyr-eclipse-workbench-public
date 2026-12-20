// SPDX-License-Identifier: Apache-2.0
#define _GNU_SOURCE
#include <pthread.h>
#include <unistd.h>
#include <sys/prctl.h>
#include <signal.h>
#include <stdatomic.h>

/* Known RAM bytes for the native DSF memory-service regression.
 * Byte elements make the expectation independent of target endianness. */
volatile unsigned char zew_memory_probe[4] = {0x12, 0x00, 0xA5, 0xFF};

/* Test-only rendezvous: keep both workers in their own symbol-bearing
 * code at the second breakpoint. A sleep in libc can expose an unknown
 * top-frame function on a runner without matching libc debug symbols. */
static atomic_uint workers_ready;
static void *worker(void *name)
{
    pthread_setname_np(pthread_self(), name);
    atomic_fetch_add_explicit(&workers_ready, 1, memory_order_release);
    for (;;) atomic_signal_fence(memory_order_seq_cst);
}
__attribute__((noinline)) void zew_first_stop(void) { __asm__ volatile(""); }
__attribute__((noinline)) void zew_second_stop(void)
{
    volatile unsigned int marker = 0; /* ZEW_STEP_START */
    marker += 1; /* ZEW_STEP_NEXT */
    __asm__ volatile("" : : "r"(marker));
}
int main(void)
{
    pthread_t first, second;
    prctl(PR_SET_PDEATHSIG, SIGKILL);
    zew_first_stop();
    zew_memory_probe[2] = 0x5A;
    usleep(400000);
    if (pthread_create(&first, 0, worker, "zew-worker-a") != 0 ||
        pthread_create(&second, 0, worker, "zew-worker-b") != 0) return 1;
    while (atomic_load_explicit(&workers_ready, memory_order_acquire) != 2)
        usleep(1000);
    zew_second_stop();
    pthread_join(first, 0);
    return 0;
}
