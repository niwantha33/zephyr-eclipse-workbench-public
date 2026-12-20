<!-- SPDX-License-Identifier: Apache-2.0 -->
# Zephyr Threads snapshot view

See every Zephyr thread in one native table: state, priority, stack used,
stack free, stack size, entry point, and a plain "look at this" note when a
stack is nearly full or a thread is waiting (blocked) or suspended.

Open it from the Zephyr menu (**Zephyr Threads (Snapshot)...**), from
**Window > Show View > Debug > Zephyr Threads**, or from the output tabs of
either debug perspective (the original Zephyr Hardware Debug layout and the
single-pane layout both carry it; neither layout is forced on you).

## How to use it

1. On the target, run the Zephyr shell command:
   - `kernel thread list` in newer Zephyr, or
   - `kernel threads` in older Zephyr.
2. Load the output one of three ways:
   - **From console** — when RTT or UART capture in the Debug Trace
     Console already received the output (Thread Analyzer output counts
     too), one click lifts the latest thread text from that console. No
     copy and paste. The view labels it with the stream and the host
     receive time of the last line.
   - **Paste snapshot** — copy the output and paste it.
   - **Open snapshot...** — save the output to a file and open it.
3. Read the table. Select a row for a plain explanation of that thread.

Thread Analyzer output (`Thread analyze:` ...) is also accepted. It has no
state, address or entry point, so those columns stay blank — the view never
guesses a value the capture did not contain.

For readable names and stack figures, build the firmware with
`CONFIG_THREAD_NAME=y` and `CONFIG_THREAD_STACK_INFO=y`. Without stack
information the stack columns stay blank and the details pane says why.

## Honest limits

- **Snapshot, not live.** The view shows the moment Zephyr printed the
  text. It does not read the board, poll the target, or update itself.
  The Workbench does not yet expose a safe, vendor-neutral live memory
  reader for a halted debug session, so no live capability is claimed.
  A true live reader would have to walk the kernel thread structures in
  target memory, and the `k_thread` layout changes with Zephyr version
  and configuration; guessing offsets could show wrong thread data
  labelled as live truth, so that reader is deliberately not faked.
  **From console** is the honest step towards it: it reuses text the
  unified console already received, from the one stream (RTT or UART)
  that printed most recently, and labels the stream and receive time.
  Debug-server and Workbench console lines never count, so the
  Workbench's own messages cannot form a fake snapshot. While halted in
  a debug session, the native CDT Debug view (backed by OpenOCD's
  Zephyr RTOS thread discovery) remains the live thread and call-stack
  view; see [Registers and thread diagnostics](DEBUG_REGISTERS_AND_THREADS.md).
- **One moment only.** If a pasted log contains several thread lists, only
  the latest complete one is shown. Mixing two moments would show threads
  that never existed together.
- **Blank stays blank.** A blank state in the capture (the idle thread
  prints one) is shown as "Not in capture", never converted into a guessed
  running or ready claim. The `*` marker Zephyr prints for the current
  thread is shown as "(current)".
- **Fail-closed parsing.** Target output is untrusted. Input is capped at
  1 MiB, 512 threads and 4096 characters per line; a malformed thread
  record rejects the whole snapshot with a plain reason instead of showing
  half a table as if it were complete. Figures that do not add up are
  shown as printed, with a warning.
- **Read-only.** No network access, no source or configuration writes, no
  target operations. The model is RTOS-level and vendor-neutral (TI
  MSPM0, ST STM32F446RE, Espressif ESP32-S3 all print the same Zephyr
  format); nothing is faked for a target that cannot provide it.

## Reading the table

- **State** uses plain words: Current, Ready, Waiting (blocked),
  Sleeping, Suspended, Dead, or Not in capture. Zephyr's own state words
  are kept in the details pane.
- **Priority**: lower number runs first; a negative number is a
  cooperative thread.
- **Use**: stack percentage as printed by Zephyr. At 85% or more the row
  is marked "Stack nearly full"; at 95% or more, "Stack almost full".
  A nearly full stack is the usual warning before a stack overflow.
- **Look at this** calls out blocked, suspended and dead threads and
  nearly full stacks in one sentence, so a stuck or starved thread is
  visible at a glance.

This view complements, and does not replace, the saved-CTF
**Zephyr Thread Timeline** and **Zephyr CPU Load** views, which show what
threads did over time rather than one snapshot.
