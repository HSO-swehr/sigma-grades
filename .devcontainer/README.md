# Devcontainer of sigma

Coding agents work in this container without asking for permission. The following is mounted from
the host:

| Host (default)              | Variable          | In the container | Note                     |
|-----------------------------|-------------------|------------------|--------------------------|
| Repository                  |                   | `/work`          |                          |
| `~/.claude`                 | `HOST_CLAUDE_DIR` | `~/.claude`      | writable                 |
| `~/.codex-devcontainer`     | `HOST_CODEX_DIR`  | `~/.codex`       | writable                 |
| `~/.gitconfig`              | `HOST_GITCONFIG`  | `~/.gitconfig`   | file, read-only          |
| `~/.ssh-devcontainer`       | `HOST_SSH_DIR`    | `~/.ssh`         | read-only                |
| `~/.config/gh-devcontainer` | `HOST_GH_DIR`     | `~/.config/gh`   | writable, token for `gh` |

Because of `CLAUDE_CONFIG_DIR`, `~/.claude` also contains `.claude.json`.

The container is defined in [compose.yaml](compose.yaml). To use other sources, copy
[env.example](env.example) to `.devcontainer/.env` (not versioned) and enter absolute paths there.
The change takes effect after a rebuild of the container. [initialize.sh](initialize.sh) creates
missing sources as empty files or directories.

Codex has its own directory, because its databases must not be used by the host and the container at
the same time. Log in once in the container with `codex login --device-auth`.

Port 8080 of the container is published on the host as `127.0.0.1:8080`. A program in the container
must listen on all interfaces (`0.0.0.0`) to be reachable there. If the port is taken on the host,
set `HOST_APP_PORT` in `.devcontainer/.env`.

## Credentials

The agents in the container can use everything in these directories. In addition, VS Code passes two
things into the container on its own:

- **Git credentials of the host.** To turn this off, set
  `"dev.containers.gitCredentialHelperConfigLocation": "none"` in the VS Code user settings on the
  host.
- **The SSH agent of the host.** `devcontainer.json` only clears `SSH_AUTH_SOCK`, the socket stays
  reachable under `/tmp`.

Therefore:

- The test and production VMs have a separate key. Either it has a passphrase, is not stored in
  `~/.ssh-devcontainer` and is never loaded with `ssh-add` (`IdentitiesOnly yes` and
  `AddKeysToAgent no` for these hosts in `~/.ssh/config`), or it is a hardware key that requires
  confirmation for each use.
- Access the VMs only from a terminal outside the devcontainer.
- The token in `gh-devcontainer` has neither `workflow` nor `write:packages`: the developer pushes
  workflows from the host, and only the CI publishes images.

## Image

`docker/build.sh dev` builds the image, the versions are defined in `docker/versions.env`. There is
no `sudo` in the container. If a tool is missing, add it to the Dockerfile.
