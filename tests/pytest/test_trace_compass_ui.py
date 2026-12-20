# SPDX-License-Identifier: Apache-2.0
"""Offline contract for the Trace Compass visual guide (not native UI qualification)."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
PLUGIN = ROOT / "plugins/io.github.niwantha33.zew.ui"
HTML = PLUGIN / "trace-compass/index.html"
JAVA = PLUGIN / "src/io/github/niwantha33/zew/ui/TraceCompassIntegrationView.java"


def test_trace_guide_uses_packaged_offline_theme():
    html = HTML.read_text(encoding="utf-8")
    guide = (PLUGIN / "getting-started/index.html").read_text(encoding="utf-8")
    assert html.split("<style>", 1)[1].startswith(guide.split("<style>", 1)[1].split("</style>", 1)[0])
    assert "trace-compass/" in (PLUGIN / "build.properties").read_text(encoding="utf-8")
    assert "default-src 'none'" in html
    assert not re.search(r'<(?:script|link|img|iframe)\b[^>]*(?:src|href)=', html)
    assert re.findall(r'<article class="panel" data-panel="(\d)"', html) == list("0123")
    assert "textContent = operation" in html
    assert "innerHTML" not in html


def test_trace_guide_action_allowlist_and_native_fallback():
    html = HTML.read_text(encoding="utf-8")
    java = JAVA.read_text(encoding="utf-8")
    actions = set(re.findall(r'<button[^>]+data-action="([a-z]+)"', html))
    allowed = set(re.findall(r'"([a-z]+)"', java.split("java.util.Set.of(", 1)[1].split(").contains(action)", 1)[0]))
    handled = set(re.findall(r'case "([a-z]+)" ->', java))
    assert actions == allowed - {"ready"}
    assert actions <= handled
    assert "if (createVisualGuide(parent))" in java
    assert "browser.addLocationListener(" in java
    assert "browser.addOpenWindowListener(" in java
    assert "value.length() > 32768" in java
    assert "savedCapture == null" in java
    assert "selected && !busy" in html
    assert "selectCapture(file.getParent())" in java
