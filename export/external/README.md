# ArchiGPT with external LLM providers

`ArchiGPT-external.archiplugin` is the ArchiGPT plugin built with support for OpenAI, Azure OpenAI,
Anthropic, Google Gemini and OpenAI-compatible endpoints, in addition to local Ollama.

- Build: `scripts/build-external.sh` (from the `feature/external-llm` branch).
- Install: Archi → Help → Manage Archi Plug-ins → Install from file.
- It has the same bundle id as the regular plugin in `export/latest/`; install only one of them.
- Configure under Window → Preferences → ArchiGPT. With an external provider, prompts and model XML leave your machine.
