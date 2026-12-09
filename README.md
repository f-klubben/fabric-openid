# fabric-openid

Fabric server mod for Minecraft 26.3. A player runs `/login`, gets a link to the
F-Klub Stregsystem OpenID provider, and the `groups` claim in the resulting
`id_token` is applied to the player as scoreboard tags.

## Requirements

- Minecraft 26.3 Fabric server with fabric-api 0.169.0+26.3
- Java 25 (`xbps-install -S openjdk25` on Void)
- An OIDC application registered at the provider (see below)

## Build

```sh
python3 scripts/fetch-deps.py   # Minecraft server jar + Fabric API into libs/
./build.sh test                 # compile and run the unit tests
./build.sh                      # build/libs/fabric-openid-0.1.0.jar
./build.sh release              # tag v0.1.0 and upload fabric-openid.jar
```

Versions live in `build.properties`; the mod metadata is filled in at build time.
The fetch script also pulls the Nimbus OAuth2/OIDC SDK, which the build shades
into the jar, so the mod has no separate library install.

Install by dropping the jar and `fabric-api-0.169.0+26.3.jar` into the server's
`mods/` directory. The mod writes `config/fabric-openid.json` on first start.

## Configuration

```json
{
  "issuer": "https://stregsystem.fklub.dk",
  "clientId": "",
  "clientSecret": "",
  "publicUrl": "https://mc.fklub.dk",
  "listenHost": "127.0.0.1",
  "listenPort": 8724,
  "tagPrefix": "fklub:"
}
```

- `issuer` is the provider origin and must match the `iss` claim exactly
  (`OIDC_ISS_ENDPOINT` in the stregsystem settings).
- `clientId` / `clientSecret` come from the provider application. Leave the
  secret empty for a public client; PKCE is always used.
- `publicUrl` is how players reach the login callback. The redirect URI is
  `publicUrl + "/callback"` and has to be registered at the provider verbatim.
- `listenHost` / `listenPort` is where the callback listener binds. With a
  reverse proxy in front, keep it on loopback and forward
  `/callback` from `publicUrl` here.
- `tagPrefix` marks the tags this mod owns; everything under it is rewritten on
  every login.

Login is disabled until `clientId` is set.

Groups are re-read from the provider every 60 seconds while a player is online, so
a group change applies without another `/login`. The tokens from a login are kept
in `config/fabric-openid-sessions.json`; deleting that file forces every player to
log in again.

## Provider application

In the stregsystem admin (*OAuth2 Provider* → *Applications*):

- Client type: public
- Authorization grant type: authorization code
- Redirect URI: `https://mc.fklub.dk/callback` (your `publicUrl` + `/callback`)
- Algorithm: RSA with SHA-2 256

The mod requests `openid profile groups` with PKCE (S256) and a nonce, verifies
the `id_token` against the published JWKS (signature, `iss`, `aud`, `exp`,
`nonce`), and then syncs tags.

## Tags

Each group becomes a lowercase, `[a-z0-9_-]`-only scoreboard tag under the
prefix, e.g. `TREO` → `fklub:treo` and `F-Kult` → `fklub:f-kult`. Tags with
other prefixes are left alone; `fklub:` tags that no longer match the claim are
removed on the next login. Use them in commands and selectors:

```mcfunction
tp @a[tag=fklub:treo] 0 64 0
```

Tags are applied when the callback comes back, so the player has to be online
for the whole login. Links expire after ten minutes and are single use.
