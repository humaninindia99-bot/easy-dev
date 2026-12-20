# Connecting the mobile / web client to Easy Dev

## 1. Start the server (on your computer or VPS)

```bash
easydev serve --hostname 0.0.0.0 --port 4096
```

- `--hostname 0.0.0.0` makes it reachable from other devices on the network
  (the default `127.0.0.1` only works on the same machine).
- Set a password before exposing it beyond localhost:
  `EASYDEV_SERVER_PASSWORD=secret easydev serve --hostname 0.0.0.0 --port 4096`
  (or `server.password` in `easydev.json`). Enter the same password in the app.

## 2. Find the right address

| Where the server runs | Address to enter in the app |
|---|---|
| Same Wi-Fi / LAN | `http://192.168.1.10:4096` (the machine's LAN IP) |
| VPS with public IP | `http://<vps-ip>:4096` (open the firewall, see below) |
| Tailscale / VPN | `http://100.x.y.z:4096` (recommended, no port forwarding) |
| Behind the companion proxy | the companion URL + `/proxy/<serverId>` |

Verify from any browser/device first: open `http://<address>:4096/health` —
you must see JSON like `{"ok":true,"healthy":true,"version":"0.1.0"}`.
The app runs this exact connectivity test (`GET /health`, falling back to
`/global/health`) before connecting.

## 3. "This address is not an Easy Dev API (got HTML). Check the URL and port."

This error means the address answered with a web page instead of JSON — you
are pointing at the wrong thing, e.g.:

- a website / router admin page / another app's web UI on that port,
- the companion website instead of its `/proxy/<serverId>` API path,
- a reverse proxy that serves a landing page for unknown paths,
- the right host but the wrong port.

Fix the URL/port so that `<address>/health` returns the JSON above.

## 4. Firewall / port-forward notes

- Linux (ufw): `sudo ufw allow 4096/tcp` · firewalld: `sudo firewall-cmd --add-port=4096/tcp --permanent && sudo firewall-cmd --reload`
- Cloud VPS: also open TCP 4096 in the provider's security group / cloud firewall.
- Home router (access from outside your LAN): forward external TCP 4096 →
  your machine's LAN IP:4096, and give the machine a static LAN IP / DHCP
  reservation. Note many ISPs use CGNAT, where port forwarding will not work.
- Safer alternatives to exposing 4096 to the internet: Tailscale/WireGuard
  VPN, an SSH tunnel (`ssh -L 4096:127.0.0.1:4096 user@host`), or the
  companion server proxy (`packages/companion`), which forwards to your
  easydev server with the stored token so the easydev port stays closed.
- Always set a server password when the port is reachable by others; the
  terminal/git endpoints can run commands in your project.
