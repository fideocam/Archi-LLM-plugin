# ArchiGPT with external LLM providers

`ArchiGPT-external.archiplugin` is ArchiGPT plus the optional **external-LLM fragment**
(`com.archimatetool.archigpt.external`): OpenAI, Azure OpenAI, Anthropic, Google Gemini and
OpenAI-compatible endpoints, in addition to local Ollama.

It contains two jars: the same core plugin as the local build, and the fragment. The local-only build in
`export/latest/` contains only the core jar and no cloud code.

- Build: `scripts/build-external.sh` (local-only: `scripts/build-local.sh`).
- Install: Archi → Help → Manage Archi Plug-ins → Install from file.
- Configure: Window → Preferences → ArchiGPT → LLM provider. With an external provider, prompts and model XML leave your machine.
- Going back to local-only: installing `export/latest/ArchiGPT.archiplugin` replaces the core jar but does not remove
  the fragment jar; delete `com.archimatetool.archigpt.external_*.jar` from Archi's `dropins` folder as well.
