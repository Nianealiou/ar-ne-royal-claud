# Arène Royale (Android)

Native Kotlin & Jetpack Compose 3D shooter with OpenGL ES 3.0 rendering, skeletal animation, AI bots, and Wi-Fi LAN multiplayer.

## Télécharger et installer l'APK depuis GitHub

Un workflow GitHub Actions (`.github/workflows/build-apk.yml`) compile automatiquement l'APK signé à chaque `git push` :

1. Poussez ce dossier vers votre dépôt GitHub (`git push`).
2. Sur GitHub, ouvrez l'onglet **Actions** et attendez la fin du workflow **Build Android APK** (vert).
3. Rendez-vous dans **Releases** (à droite de la page du dépôt) puis ouvrez **Arène Royale — Dernier APK** et téléchargez **`AreneRoyale.apk`** directement sur votre téléphone Android (ou récupérez **`AreneRoyale-apk`** dans les artefacts de l'onglet **Actions**).
4. Ouvrez le fichier `AreneRoyale.apk` sur Android et autorisez l'installation depuis cette source si demandé.

## Features
- **5 Playable 3D Arenas**: Jungle, Ville (City), Désert, Neige (Snow), Entrepôt (Warehouse) with precomputed navigation meshes and spatial collision grids.
- **5 Game Modes**: Battle Royale (cargo plane drop, parachute, storm zone, chests), Match à mort par équipe (TDM), Domination (3 capture zones), Capture du drapeau (CTF), and Entraînement (Target Range).
- **27 Weapons & 5 Grenade Types**: Pistols, SMGs, rifles, shotguns, sniper/railgun, minigun, flamethrower, rocket/grenade launchers, plus Frag, Smoke, Flash, Molotov, and Poison grenades.
- **Customization & Progression**: 6 rigged characters (Swat, Punk, Casual Hoodie, Worker, Soldier, Punk F), hat/hair/vest/camo look options, 3-slot weapon & grenade loadouts, FPS/TPS view toggle, and 3-tier progression.
- **Audio & Controls**: Multi-channel OGG sound effects, ambient loops, French voice cues (`TextToSpeech`), twin-stick touch HUD, gyroscope aim option, and full graphics/audio settings.
- **Wi-Fi LAN Multiplayer**: Host & join matches over local Wi-Fi via NSD service discovery, room code/QR connection, and low-latency TCP state synchronization.