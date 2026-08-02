# MCPs RECOMENDADOS — Projeto UniTV EAIGO+ → Roku Port
## Para usar no AntiGravity IDE

---

## 🔧 MCPs ESSENCIAIS PARA REVERSE ENGINEERING

### 1. JADX MCP
**Para:** Decompilação de APK para Java/Kotlin legível
- **Repositório:** https://github.com/vinayak-mehta/jadx-mcp (ou similar)
- **Alternativa direta:** Use JADX CLI via MCP de Shell/Terminal
- **Como usar:** `jadx -d ./output app.apk` — decompila todo o APK
- **Busca:** `grep -r "retrofit\|okhttp\|baseUrl" ./output/`

### 2. APKTool MCP  
**Para:** Extrair AndroidManifest.xml, resources, strings, layouts
- **Repositório:** https://github.com/iBotPeaches/Apktool
- **Uso via shell:** `apktool d app.apk -o ./decoded/`
- **Resultado:** Manifest legível, res/values/strings.xml, layouts

### 3. Shell / Terminal MCP (CRÍTICO)
**Para:** Rodar JADX, APKTool, grep, análise de arquivos
- **Repositório:** https://github.com/modelcontextprotocol/servers/tree/main/src/everything
- **Ou:** https://github.com/ferrislucas/iterm-mcp (macOS)
- **Windows:** https://github.com/nickclyde/windows-terminal-mcp
- **Indispensável para:** grep em código decompilado, análise de assets, extração de strings

### 4. Filesystem MCP
**Para:** Ler, listar e analisar arquivos do APK extraído
- **Repositório oficial:** https://github.com/modelcontextprotocol/servers/tree/main/src/filesystem
- **Uso:** Navegar pela estrutura do APK decompilado, ler arquivos de config, assets

---

## 🌐 MCPs DE PESQUISA E DOCUMENTAÇÃO

### 5. Fetch / Web Fetch MCP (CRÍTICO para BrightScript)
**Para:** Acessar documentação oficial da Roku em tempo real
- **Repositório oficial:** https://github.com/modelcontextprotocol/servers/tree/main/src/fetch
- **Uso:** A IA consulta https://developer.roku.com/docs/... antes de escrever qualquer código
- **Essencial para:** Eliminar alucinações de API BrightScript

### 6. Brave Search MCP
**Para:** Pesquisa web geral (fóruns Roku, Stack Overflow, GitHub issues)
- **Repositório:** https://github.com/modelcontextprotocol/servers/tree/main/src/brave-search
- **Requer:** Brave Search API key (gratuita no plano básico)
- **Uso:** Pesquisar soluções de bugs BrightScript, exemplos de código

---

## 📂 MCPs DE ORGANIZAÇÃO E MEMÓRIA

### 7. Memory MCP (MUITO IMPORTANTE para projetos longos)
**Para:** A IA guardar conhecimento persistente entre sessões
- **Repositório oficial:** https://github.com/modelcontextprotocol/servers/tree/main/src/memory
- **Uso crítico:** Guardar o `APP_COMPLETE_ANALYSIS.md` em memória para que a IA nunca perca o contexto do APK analisado
- **Benefício:** Evita ter que re-explicar o projeto toda vez que abrir uma nova sessão

### 8. SQLite MCP
**Para:** Se o APK usar banco de dados SQLite local
- **Repositório:** https://github.com/modelcontextprotocol/servers/tree/main/src/sqlite
- **Uso:** Abrir e consultar .db extraídos do APK

---

## 🔍 MCPs DE ANÁLISE AVANÇADA

### 9. Semgrep MCP (para análise de segurança do código)
**Para:** Encontrar padrões de código automaticamente (chaves hardcoded, endpoints, auth flows)
- **Repositório:** https://github.com/semgrep/mcp-server-semgrep
- **Uso:** Detectar padrões como chaves AES hardcoded, URLs hardcoded, SharedPreferences com dados sensíveis

### 10. Git MCP
**Para:** Controle de versão do projeto Roku que será criado
- **Repositório oficial:** https://github.com/modelcontextprotocol/servers/tree/main/src/git
- **Uso:** Manter histórico das versões do canal Roku em desenvolvimento

---

## 📋 SETUP RECOMENDADO NO ANTIGRAVITY

### Configuração Prioritária (instale nesta ordem):

**ETAPA 1 — Base:**
1. `Filesystem MCP` — para acessar arquivos do APK
2. `Shell/Terminal MCP` — para rodar JADX e APKTool
3. `Fetch MCP` — para consultar documentação Roku

**ETAPA 2 — Pesquisa:**
4. `Brave Search MCP` — para pesquisas gerais
5. `Memory MCP` — para persistir o conhecimento do APK

**ETAPA 3 — Avançado:**
6. `Semgrep MCP` — para análise automática de padrões
7. `Git MCP` — para versionar o projeto Roku

---

## 🎯 WORKFLOW COMPLETO COM OS MCPs

```
1. [Shell MCP] → apktool d app.apk → extrai estrutura
2. [Shell MCP] → jadx -d output/ app.apk → decompila código
3. [Filesystem MCP] → lê AndroidManifest.xml → documenta permissões/activities
4. [Shell MCP] → grep -r "http\|retrofit\|okhttp" → encontra endpoints
5. [Semgrep MCP] → scan por chaves hardcoded e padrões auth
6. [Filesystem MCP] → lê assets/ → encontra configs e chaves
7. [Memory MCP] → salva toda análise em memória persistente
8. [Fetch MCP] → consulta docs Roku antes de cada linha de código
9. [Shell MCP] → testa/valida código BrightScript
10. [Git MCP] → versiona o progresso do port
```

---

## 🔗 LINKS DIRETOS PARA INSTALAÇÃO

- **MCP oficial (todos):** https://github.com/modelcontextprotocol/servers
- **Awesome MCP (lista curada):** https://github.com/punkpeye/awesome-mcp-servers
- **AntiGravity docs MCP:** verifique a documentação do AntiGravity para o método de instalação específico da plataforma

---

## ⚠️ NOTA SOBRE RAG (Retrieval-Augmented Generation)

Para o caso específico da documentação BrightScript, ao invés de RAG local, o **Fetch MCP** é mais eficiente porque:
- A documentação da Roku está online e atualizada
- RAG local exigiria indexar toda a doc manualmente
- Com Fetch MCP, a IA consulta sempre a versão mais recente

Se quiser RAG local para o código do projeto Roku em si, considere:
- **Chroma MCP:** https://github.com/chroma-core/chroma-mcp
- **Qdrant MCP:** https://github.com/qdrant/mcp-server-qdrant

---

*Instale no mínimo: Filesystem + Shell + Fetch + Memory. Com esses quatro o projeto já funciona muito melhor.*
