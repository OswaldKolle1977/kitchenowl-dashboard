# KitchenOwl Dashboard — Kiosk Satellite Plugin

Zwei eigenständige **Native-Dashboard-Karten** für **Kiosk Satellite**, direkt verbunden mit deiner selbst gehosteten **KitchenOwl**-Instanz:

1. **KitchenOwl Einkaufsliste (`kitchenowl-dashboard.shopping_list`)** — Nach Kategorien gruppierte Liste mit großen Touch-Zielen, sofortigem Abhaken und direkter Schnell-Eingabe.
2. **KitchenOwl Rezepte (`kitchenowl-dashboard.recipes`)** — Durchsuchbares Rezeptbuch mit nativem Detail-Overlay, Portions-Skalierung, Schritt-für-Schritt-Zubereitung und direkter Übernahme der skalierten Zutaten auf die Einkaufsliste.

## Authentifizierung & Auto-Refresh

Das Plugin meldet sich mit Benutzername und Passwort an `POST /api/auth` an. Das kurzlebige `access_token` wird automatisch vor Ablauf (`120s` Puffer) über `GET /api/auth/refresh` erneuert; bei `401` erfolgt ein transparenter Re-Login.

> **Sicherheitshinweis:** Im exportierten Projekt sind keinerlei Zugangsdaten hinterlegt. URL, Benutzername und Passwort trägst du erst lokal auf deinem Tablet in den Kiosk-Satellite-Plugin-Einstellungen ein.

## Automatischer Build auf GitHub (nach jeder Änderung)

Der enthaltene Workflow `.github/workflows/build-and-release.yml` übernimmt alles automatisch:

- **Bei jedem Push auf `main`**: Lädt automatisch das offizielle Kiosk Satellite SDK 1, kompiliert `plugin.jar`, packt das fertige `.zip` inklusive `.sha256` und legt es direkt unter **GitHub → Actions → Artifacts** zum Download ab (installierbar über *Plugin Manager → Developer Tools → Install from ZIP*).
- **Bei jedem Tag (`v*`)**: Veröffentlicht automatisch ein vollständiges **GitHub Release**, das direkt über **Kiosk Satellite → Settings → Plugin Manager → Add plugin** per Repository-URL installiert werden kann.

## Schnellstart: Zu GitHub hochladen

```bash
git init -b main
git add .
git commit -m "Initial KitchenOwl Kiosk Satellite plugin"
gh repo create kitchenowl-dashboard --public --source=. --remote=origin --push
git tag v1.0.0 && git push origin v1.0.0
```
