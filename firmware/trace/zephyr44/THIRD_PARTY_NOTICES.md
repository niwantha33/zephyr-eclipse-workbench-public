Zephyr Eclipse Workbench — experimental trace integration

Original Workbench additions: Apache-2.0.

The historical patcher contained source anchors and retained/modified fragments
from Zephyr at commit 684c9e8f32e4373a21098559f748f06915f950c9.
The referenced upstream files declare Apache-2.0. The applicable copyright
notices in the inspected upstream headers include:

Kconfig: Copyright (c) 2015 Wind River Systems, Inc.
tracing_core.c, include/tracing_core.h, tracing_format_async.c:
Copyright (c) 2019 Intel corporation

Exact source references:
https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/subsys/tracing/Kconfig (Git blob 429e257e681fb3195c50cfc6f3bcacb8b9ac26b1)
https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/subsys/tracing/CMakeLists.txt (Git blob cbb7513ecf56fd48d88f8bb14da4a1ff0f4c12dd)
https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/subsys/tracing/tracing_core.c (Git blob 90051505512d50b65e28ab748c5d1dc953f7a8ba)
https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/subsys/tracing/include/tracing_core.h (Git blob 84eab0eb8e6d37f1e69a62f3a5682729c6194395)
https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/subsys/tracing/tracing_format_async.c (Git blob 1b13026878757389945455ba197a84ca46a53f92)

The current Workbench recipe uses only exact input/output Git blob IDs and local
line edits; it no longer embeds upstream anchor or replacement excerpts.
The script modifies those files only on explicit opt-in; their existing notices
remain in the modified files. See the repository root LICENSE for Apache-2.0.
SEGGER RTT is a separately installed upstream module with its own header terms;
the Workbench backend uses its API but does not ship the SEGGER module.
