# KitchenOwl Dashboard

Offizielles **Kiosk Satellite SDK 1** Native-Dashboard-Plugin für selbst gehostete **KitchenOwl**-Instanzen.

## Enthalten: Zwei separate Native-Dashboard-Karten

1. **`plugin:kitchenowl-dashboard/shopping-list` — KitchenOwl Einkaufsliste** (`assets/cards/shopping-list.json`)
   - Zeigt offene Artikel direkt im Native Dashboard an (nach Kategorien sortierbar)
   - Tippen auf einen Artikel hakt ihn direkt in KitchenOwl ab
   - Schnelleingabe über natives Kiosk-Satellite-Overlay (`QuickAddOverlay`) und Listenwechsel
2. **`plugin:kitchenowl-dashboard/recipes` — KitchenOwl Rezepte** (`assets/cards/recipes.json`)
   - Zeigt alle Rezepte des KitchenOwl-Haushalts mit Kategorie, Zubereitungszeit und Portionen
   - Rezept-Such-Overlay (`RecipeSearchOverlay`) sowie Detail-Overlay (`RecipeDetailOverlay`) mit Portionsskalierung (1–16), Zubereitungsschritten und 1-Tap-Übernahme ausgewählter Zutaten auf die Einkaufsliste

## Automatischer Build (Android DEX) via GitHub Actions

Jeder Push auf `main` startet automatisch `.github/workflows/build-and-release.yml`:
1. Lädt das offizielle `jxlarrea/kiosk-satellite-plugins` SDK 1 (`me.jxl.kiosk.plugins.*`).
2. Kompiliert alle Java-8-Quellen mit `javac --release 8` und erzeugt eine echte Android-DEX-`plugin.jar` via `d8`.
3. Validiert `kiosk-satellite-plugin.json` sowie alle Assets unter `assets/` und erstellt `dist/kitchenowl-dashboard-<version>.zip`, `.sha256` und `dist/kiosk-satellite-plugin.json`.
4. Bei einem Tag wie `v1.0.0` wird automatisch ein GitHub Release erstellt, das direkt im **Kiosk Satellite Plugin Manager** installiert werden kann.

## Installation in Kiosk Satellite

1. Öffne **Settings → Plugin Manager → Add plugin** in Kiosk Satellite (ab Version `2026.10.40`).
2. Füge die URL dieses öffentlichen GitHub-Repositories ein und installiere das aktuelle Release.
3. Hinterlege in den Plugin-Einstellungen:
   - **KitchenOwl Server-URL** (Standard: `https://kitchenowl.heimnetz.lan`)
   - **Benutzername** & **Passwort** (JWT Auto-Refresh via `GET /api/auth/refresh`)
   - **Haushalts-ID** (Standard: `1`)
4. Füge im Native Dashboard Editor die Karten **KitchenOwl Einkaufsliste** und **KitchenOwl Rezepte** hinzu.
