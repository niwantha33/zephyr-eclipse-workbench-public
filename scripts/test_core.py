#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Exercise Java core and local tools inventory; packaging enables requirement tests."""
from pathlib import Path
import os
import shutil
import subprocess
import sys

from javac_argfile import compile_sources

root = Path(__file__).resolve().parents[1]
os.environ['ZEW_TEST_PYTHON'] = sys.executable
# The Python tool inventory now contains hundreds of test cases. On the
# Windows publication runner, startup and mocked network retry tests can
# exceed the old 90-second *whole-suite* budget even though individual tests
# continue to pass. Keep a finite 4-minute guard for the complete suite;
# Java/process tests below retain their tighter 90-second individual limits.
PYTHON_TOOLS_SUITE_TIMEOUT = 240
subprocess.run([sys.executable, '-m', 'unittest', 'discover', '-s', 'tests/tools', '-v'],
               check=True, cwd=root, timeout=PYTHON_TOOLS_SUITE_TIMEOUT)
# Keep this outer timeout above the asset test's bounded Node.js parser
# timeout, including slow Windows runner Python process startup overhead.
subprocess.run([sys.executable, 'scripts/test_hardware_studio_assets.py'],
               check=True, cwd=root, timeout=90)
subprocess.run([sys.executable, 'scripts/test_configuration_studio_visual_assets.py'],
               check=True, cwd=root, timeout=90)
subprocess.run([sys.executable, 'scripts/test_native_report_discovery.py'],
               check=True, cwd=root, timeout=90)
out = root / 'build-core-tests'
out.mkdir(exist_ok=True)
shutil.copyfile(root / 'plugins/io.github.niwantha33.zew.core/src/svd-part-mappings.json', out / 'svd-part-mappings.json')
shutil.copyfile(root / 'plugins/io.github.niwantha33.zew.core/src/svd-download-catalog.json', out / 'svd-download-catalog.json')
shutil.copytree(root / 'plugins/io.github.niwantha33.zew.core/quick-help', out / 'quick-help', dirs_exist_ok=True)
suffix = '.exe' if os.name == 'nt' else ''
java_home = os.environ.get('JAVA_HOME')
def tool(name):
    value = str(Path(java_home) / 'bin' / (name + suffix)) if java_home else shutil.which(name)
    if not value or not Path(value).is_file():
        raise SystemExit(f'{name} not found. Install an open-source JDK 21 and set JAVA_HOME.')
    return value

sources = sorted((root / 'plugins/io.github.niwantha33.zew.core/src').rglob('*.java'))
sources += sorted((root / 'tests/core').glob('*.java'))
# Reuse the real editor's JFace-independent index and completion engine in CI.
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/HardwareStudioDocument.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/ConfigurationStudioVisualDocument.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/ConfigurationStudioVisualRequest.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/ObservatoryDesktopLaunch.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/MemoryProfilerJson.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/CodeAssuranceReviewModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/ThreadTimelineReport.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/ThreadCpuLoad.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/ContentionReport.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/OfflineTraceAnalysisService.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/OfflineTraceViewModels.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/MemoryTraceReport.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/TracepointReport.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlDocumentModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlTreeProjection.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlFlowGraph.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/DtsGraphModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/DtsGraphLoader.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/UmlClassModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/UmlProjectGraph.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlSourceLoader.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlPythonLaunch.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlBindingIntelligence.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlHardwareModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlTwisterModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlDiagnosticModel.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlScalarEdit.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/YamlPatchValidator.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/MemoryProfilerLayout.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/MemoryProfilerReportGuard.java']
sources += [root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/DevicetreeIndex.java',
            root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/DevicetreeAssist.java',
            root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/DevicetreeEditorDiagnostics.java',
            root / 'plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/CodeRuleMarkers.java']
compile_sources(tool('javac'), root, out, sources)
subprocess.run([tool('java'), '-cp', str(out), 'CoreTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ProcessLifecycleTests'], check=True, cwd=root, timeout=60)
subprocess.run([tool('java'), '-cp', str(out), 'AiIntegerModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'AiZephyrProjectTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.AiDatasetTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.AiVisualPipelineTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.AiAdvancedPipelineTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.AiDspDeploymentTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'QuickHelpCatalogTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'HardwareStudioDocumentTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationStudioVisualDocumentTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationStudioVisualRequestTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ObservatoryDesktopLaunchTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ZephyrSelectionIdentityTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'EmbeddedHubBoardCatalogueTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ZephyrReferenceCatalogTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '--add-modules', 'jdk.httpserver', '-cp', str(out), 'UpdateTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SetupTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ProjectFilesTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ApplicationDiscoveryTests'], check=True, cwd=root, timeout=90)


subprocess.run([tool('java'), '-cp', str(out), 'EditorTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'MemoryProfilerJsonTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeAssuranceReviewModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ThreadTimelineReportTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ThreadCpuLoadTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ContentionReportTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'OfflineTraceAnalysisServiceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'MemoryTraceReportTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'TracepointReportTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlDocumentModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlTreeProjectionTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlFlowGraphTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DtsGraphModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DtsGraphLoaderCancellationTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'UmlClassModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'UmlProjectGraphTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlSourceLoaderTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlBindingIntelligenceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlHardwareModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlTwisterModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlDiagnosticModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'YamlScalarEditTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'MemoryProfilerLayoutTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'MemoryProfilerReportGuardTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.ui.DevicetreeAssistTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.ui.DevicetreeEditorDiagnosticsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ProjectTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BuildHostRequirementsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BuildReliabilityTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BuildFailureInvestigatorTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BuildFailureLogsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BuildProfileTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BuildProfileChoicesTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationStudioTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'GeneratedConfigDiffTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationStudioDiagnosticsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'StudioEvidenceInspectorTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationEvidenceReceiptTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationFailureEvidenceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'KconfigTraceEvidenceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'TraceKconfigProfileTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ElfSymbolsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'GuidedOverlaySaveTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DevicetreeSourceTraceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DevicetreeOverlaySupportTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BeginnerHardwareGuideTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DevicetreeMemoryMapTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'FocusedConfigurationModelTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'TargetOperationsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'EspressifFlashSafetyTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DebugServerDiagnosticsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'EspressifOpenOcdTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'OpenOcdRegistryTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'DebugPortsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DebugBackendTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DebugLaunchReadinessTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeRuleEngineTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'InitializationDiagnosticTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'BufferBoundsDiagnosticTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ResourceLifetimeDiagnosticTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DeadCodeDiagnosticTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DiagnosticValidationTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DiagnosticInitializationBoundsValidationTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Rel06IsrBlockingTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Rel02Rel06BoundaryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Hp01FunctionComplexityTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Hp03NumericTokenTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Rel01CallShapeTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Hp02MeaningfulNameTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Hp04CommentRationaleTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.Hp06ControlNestingTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.HpReadabilityBoundaryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.R03UnsafeApiTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.CommentSecurityBoundaryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.CodeAssuranceMainTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.CodeAssuranceInputStatusTests'], check=True, cwd=root, timeout=90)
subprocess.run([sys.executable, 'scripts/test_rac17_roundtrip.py', '--classes', str(out)], check=True, cwd=root, timeout=480)
subprocess.run([tool('java'), '-cp', str(out), 'CodeRuleConfigLoaderTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.ui.CodeRuleMarkersTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeProvenanceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.ProvenanceBoundaryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.EngineConfigIntegrationTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeProvenanceStoreTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.McpLaunchPreviewTests'],
               check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.NativeReportRunnerTests'],
               check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeSignoffTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeSignoffAdvisoryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeHumanizeTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeTeamPatternsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'CodeSignoffStoreTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'io.github.niwantha33.zew.core.DemoConfigurationCompatibilityTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'OpenOcdThreadCheckTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'DebugConsoleOutputTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'UnifiedConsoleLogTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'TraceConsoleCapabilitiesTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'RttTcpReaderTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'DebugSessionSelectionTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdDeviceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdSourceSnapshotTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdDevicetreeLinkerTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdPreferredSourceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'RegisterPresentationTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'RegisterWriteValueTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdAutoDiscoveryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdDiscoveryRootsTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdDownloadCatalogTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdVendorFixturesTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'VendorSvdFixtureTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdTargetEvidenceTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'SvdPartCompatibilityTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'GitHubSvdProvisionerTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'VendorSvdProvisionerTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ConfigurationDiagnosisTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'InvestigationBundleTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'PhysicalOperationLockTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'FaultLogAnalysisTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'FaultRegisterInputTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ZephyrThreadSnapshotTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'ThreadConsoleCaptureTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'DebugSourcePathsTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'FlashDebugBuildTests'], check=True, cwd=root, timeout=90)

subprocess.run([tool('java'), '-cp', str(out), 'GpioUsageRegressionTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'RegisterHistoryTests'], check=True, cwd=root, timeout=90)
subprocess.run([tool('java'), '-cp', str(out), 'RegisterSparklineTests'], check=True, cwd=root, timeout=90)
