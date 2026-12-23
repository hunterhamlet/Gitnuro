# Roadmap del fork de Gitnuro

Uso principal: varios worktrees en paralelo, cada uno con un agente distinto (UI, servicios, unit tests…),
y varios repos por perfil.

Meta: llevar Gitnuro a lo que ofrece GitKraken, empezando por las versiones en la nube
(GitHub.com, GitLab.com, Bitbucket Cloud). Las versiones Enterprise o self-hosted y Azure van después.

---

## Fase 0 · Preparar el fork
- [x] El aviso de actualizaciones apunta a `hunterhamlet/Gitnuro` (o se desactiva)

## Fase 1 · Stash mejorado
Para el día a día y para el trabajo con agentes. Hoy Gitnuro siempre manda todos los cambios al stash.
- [x] Stash solo de los archivos seleccionados (también por carpeta, con mensaje opcional)
- [ ] Stash de hunks o líneas específicas
- [x] Stash solo de lo que está en stage: es el comportamiento del botón Stash (si no hay nada en stage, guarda todo)
- [ ] Stash dejando el stage intacto (keep index)
- [ ] Mostrar en cada stash de qué rama y worktree viene (Git comparte la lista de stashes entre todos los worktrees)
- [ ] Filtrar la lista de stashes por el worktree o la rama actual

## Fase 2 · Perfiles y workspaces ⭐ PRIORIDAD
Los perfiles van primero porque los workspaces y las integraciones dependen de ellos.

**Perfiles**
- [ ] Modelo de perfil: nombre, `user.name`, `user.email`
- [ ] Llave de firma por perfil (GPG, y firma con SSH)
- [ ] Llave SSH y credenciales HTTPS por perfil
- [ ] Crear, editar, borrar y duplicar perfiles (pantalla de ajustes)
- [ ] Cambiar de perfil desde la barra superior
- [ ] Aplicar la identidad del perfil a cada repo (config local del repo) al abrirlo o hacer commit
- [ ] Guardar los secretos de forma segura (keyring del sistema)

**Workspaces**
- [ ] Un workspace es un grupo de repos dentro de un perfil (ej. perfil **Deus** → repos backend, frontend, data)
- [ ] Varios workspaces por perfil y varios repos por workspace
- [ ] Al abrir un workspace se abren sus repos en pestañas
- [ ] Vista general del workspace: rama actual, cambios pendientes y commits adelante o atrás por repo
- [ ] Fetch y pull de todos los repos del workspace

## Fase 3 · Gitflow
- [ ] Inicializar Gitflow (ramas `main`/`develop` y prefijos), compatible con la config `gitflow.*` del CLI `git-flow`
- [ ] Feature: start / finish / publish
- [ ] Release: start / finish (con tag) / publish
- [ ] Hotfix: start / finish (con tag)
- [ ] Bugfix y support
- [ ] Panel o menú de Gitflow en la UI y ramas agrupadas por tipo

## Fase 4 · Undo/Redo
Con el reflog; solo operaciones locales, nunca push.
- [ ] Deshacer y rehacer commit, amend, checkout, reset, merge, rebase, borrar rama y stash
- [ ] Historial de acciones visible y atajos Ctrl+Z / Ctrl+Shift+Z

## Fase 5 · Integraciones en la nube: GitHub.com, GitLab.com, Bitbucket Cloud
**Base común**
- [ ] Capa de proveedores (interfaz común + una implementación por servicio), cliente HTTP con Ktor
- [ ] Cuentas ligadas al perfil (un perfil puede tener cuenta de GitHub, GitLab y Bitbucket)
- [ ] Detectar el proveedor a partir de la URL del remoto

**Por proveedor (GitHub → GitLab → Bitbucket)**
- [ ] Login: GitHub OAuth device flow o PAT; GitLab OAuth o PAT; Bitbucket API token
- [ ] Listar los repos de la cuenta y clonar desde la lista
- [ ] Fork desde la app
- [ ] **Pull/Merge Requests:** listar, ver detalle, diff y estado de CI
- [ ] **Crear PR/MR** (rama origen y destino, título, descripción, reviewers, draft)
- [ ] Comentar, aprobar y hacer merge de PR/MR
- [ ] Hacer checkout de la rama de un PR
- [ ] **Issues:** listar, ver, crear y crear una rama desde un issue
- [ ] Marcar en el grafo los commits y ramas que tienen PR abierto
- [ ] Launchpad: PRs e issues de todos los repos del workspace

## Fase 6 · Productividad
**Archivos pesados (Git LFS)** (hoy funciona en segundo plano si el repo ya usa LFS, pero no tiene UI)
- [ ] Inicializar LFS en un repo
- [ ] Mandar archivos o extensiones a LFS desde la UI (`git lfs track`, editar `.gitattributes`)
- [ ] Ícono para los archivos que están en LFS, en el status y en el diff
- [ ] Aviso al hacer stage de un archivo pesado que no está en LFS
- [ ] Locks de LFS: bloquear y desbloquear archivos

**Filtros del log**
- [ ] Mostrar solo la rama actual
- [ ] Ocultar ramas remotas
- [ ] Mostrar u ocultar la columna de autor y fecha
- [ ] Filtrar por autor, fecha o ruta

**Worktrees**
- [ ] Listar worktrees
- [ ] Crear un worktree desde una rama o un commit
- [ ] Abrir un worktree en una pestaña
- [ ] Borrar, bloquear y podar worktrees
- [ ] Etiqueta o descripción por worktree (ej. "UI", "servicios", "unit tests") para saber qué agente trabaja en cuál
- [ ] Vista de todos los worktrees de un repo: rama, cambios pendientes y commits adelante o atrás

**Terminal integrada**
- [ ] Panel de terminal con JediTerm + pty4j (lo que usa IntelliJ) dentro de Compose vía `SwingPanel`
- [ ] Se abre en la carpeta del repo o worktree actual
- [ ] Mostrar u ocultar con un atajo y que siga el tema de la app

## Fase 7 · Diffs y conflictos
- [ ] Editor de conflictos de 3 vías (ours / theirs / resultado) con JGit `MergeAlgorithm`
- [ ] Elegir por bloque: ours, theirs, ambos, o editar a mano
- [ ] Marcar el archivo como resuelto y seguir con el merge, rebase o cherry-pick
- [ ] Editor de archivos integrado (con resaltado de sintaxis)
- [ ] Crear patch desde commits o cambios
- [ ] Aplicar patch

## Fase 8 · Arrastrar y soltar
- [ ] Arrastrar una rama sobre otra → menú de merge, rebase o crear PR
- [ ] Arrastrar una rama local a su remota → push
- [ ] Arrastrar un commit sobre una rama → cherry-pick

## Fase 9 · IA: archivos de IA y mensajes de commit
**Sección de archivos de IA**
- [ ] Detectar los archivos de IA del repo: `CLAUDE.md`, `AGENTS.md`, `GEMINI.md`, `.claude/` (skills, commands, agents, settings), `.mcp.json`, `.cursor/rules`, `.github/copilot-instructions.md`
- [ ] Panel propio que los agrupa y permite abrirlos
- [ ] En el status, sus cambios aparecen en un grupo aparte del código

**Mensajes con IA**
- [ ] Generar el mensaje a partir de los cambios en stage
- [ ] Proveedores configurables: Ollama local, Claude API u otros compatibles
- [ ] Respetar convenciones (Conventional Commits, idioma, largo)
- [ ] Descripción de PR generada con IA (aprovecha la fase 5)

## Fase 10 · Enterprise / self-hosted
- [ ] GitHub Enterprise Server (URL de API propia)
- [ ] GitLab self-managed
- [ ] Bitbucket Data Center
- [ ] Certificados propios / CA corporativa

## Después
- [ ] Azure DevOps (repos, PRs, work items)
