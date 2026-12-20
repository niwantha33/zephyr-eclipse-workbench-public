<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-07E — Read-only MCP configuration preview

Use **Zephyr > Advanced Diagnostics > Read-only MCP Configuration Preview...**.
Select an absolute trusted local Python executable, the trusted updated Workbench
source checkout's zew.py (including its sibling zew_evidence package), and a
previously reviewed evidence ZIP. Obtain graph_sha256 from the existing
`python zew.py inspect --input <reviewed.zip>` workflow (check CLI help
for the exact installed version). Review the bundle contents independently
before supplying this graph digest. It is not the ZIP file's SHA-256.

The preview produces a generic JSON command/args object, with isolated
Python flags and fixed serve --mcp arguments, --expected-graph-sha256 and
--allow-client-read. Copy it manually into an explicitly approved local
MCP client using that client's configuration format. The GUI does not
write settings, start clients, execute the checkout, or read the archive.
The selected interpreter, checkout and client are not authenticated.
The current installed UI does not itself supply a standalone MCP CLI.

The optional graph pin is checked by the updated server against the
already parsed and integrity-checked graph before any protocol response.
A mismatch or malformed pin refuses the session. Replacing the bundle
with a different valid graph is refused. This is graph identity, not
signature or producer authenticity. Legacy CLI invocations without a
pin retain their existing explicit disclosure authorization behavior;
GUI-generated configurations always include the pin. The server still
offers only the three existing historical snapshot tools.

Use only a trusted client: review its treatment of local evidence,
including onward transmission, independently. The preview's authorization
does not authorize an external model or service. No shell, writes,
arbitrary paths, live workspace, debug probe or target operations are
added. No new dependencies or automatic network activity.

Regression tests cover fixed arguments, explicit authorization, escaping,
graph replacement and startup refusal before any MCP output. Existing
core test suite discovers/invokes them. Exact-head CI, installed GUI,
real client interoperability and independent security/privacy review
remain pending. G0/G4 and release gates unchanged. Rollback: revert ECO-07E.
