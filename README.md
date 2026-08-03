# CustomDiscs — saját zene minden zenecédére (Minecraft 26.1.2)

Minden vanilla zenecédéhez (13, cat, pigstep, precipice, lava_chicken, …) saját zenét rendelhetsz.
Amikor a cédét beteszed a **jukeboxba**, a te zenéd szól — helyes hosszal, saját névvel a tooltipben
és a „Now playing” feliratban, comparator kimenettel, vagyis mindenben úgy, mint a vanilla.

## Hogyan működik

A kliens csak olyan hangot tud lejátszani, ami nála **megvan** — ezért kell egy resource pack.
26.1.2-ben a `jukebox_song` egy datapack registry, így a plugin két dolgot generál:

| Csomag | Hova | Mit tesz |
|---|---|---|
| **datapack** | `world/datapacks/CustomDiscs/` | felülírja a `minecraft:jukebox_song/<cédé>` bejegyzést → a saját hangra, saját hosszra, saját névre mutat |
| **resource pack** | `plugins/CustomDiscs/CustomDiscs-ResourcePack.zip` | a hangfájlok, amiket a plugin egy mini webszerveren kiszolgál és belépéskor kiküld |

Ezért nincs benne semmi hack: a jukeboxot továbbra is a vanilla logika kezeli.
Amelyik cédéhez nem adsz zenét, az marad a vanilla zenéjén.

## Használat

1. **Zenék bemásolása:** `plugins/CustomDiscs/songs/`
   A fájlt a cédéről nevezd el, és a plugin magától felismeri:

   ```
   plugins/CustomDiscs/songs/13.mp3          -> Music Disc 13
   plugins/CustomDiscs/songs/pigstep.mp3     -> Music Disc Pigstep
   plugins/CustomDiscs/songs/lava_chicken.ogg
   ```

   `mp3`, `wav`, `flac`, `m4a`, `opus`, `ogg` mind jó — a plugin **ffmpeg**-gel automatikusan
   mono Ogg Vorbis-ra konvertálja (a gépeden `C:\ffmpeg\bin\ffmpeg.exe` már megvan, megtalálja).
   Mono azért kell, mert a Minecraft a sztereó hangot nem tudja távolság szerint halkítani.

2. **Nevek beállítása** — `plugins/CustomDiscs/config.yml`:

   ```yaml
   discs:
     music_disc_13:
       song: "13.mp3"                                  # elhagyható, ha a fájlnév = cédé neve
       name: "&bRick Astley &7- &fNever Gonna Give You Up"
     music_disc_pigstep:
       song: ""
       name: "&#ff8800Sajat zene &7- &fPigstep helyett"
   ```

   `name` üresen hagyva a fájlnév lesz a kiírt név. `&` színkódok és `&#RRGGBB` hex szín működik.
   A `length` (másodperc) és `comparator` (0–15) opcionális — a hosszt a plugin a fájlból olvassa ki.

3. **Élesítés:** `/customdiscs reload`, vagy szerver újraindítás.
   Aki **már bent van** a szerveren, annak **újra be kell lépnie** — a jukebox_song lista csak
   belépéskor megy át a kliensre. Ez a Minecraft működése, nem a plugin hibája.

## Parancsok

| Parancs | Mit tesz |
|---|---|
| `/customdiscs list` | melyik cédén mi szól (a vanillán maradtak is látszanak) |
| `/customdiscs reload` | config újraolvasás + csomagok újraépítése + kiküldés |
| `/customdiscs pack` | a resource pack linkje, SHA-1-je, mérete |
| `/customdiscs send [játékos\|*]` | csomag újraküldése |

Jog: `customdiscs.admin` (alapból op). Aliasok: `/cdiscs`, `/cdisc`.

## Resource pack kiszolgálás

Alapból a plugin saját mini webszervert indít a **8123** porton, és belépéskor kiküldi a csomagot.

- **LAN / helyi játék:** semmi teendő.
- **Internetről játszanak:** a `config.yml`-ben írd be a publikus IP-t vagy domaint, és nyisd ki a portot:

  ```yaml
  resource-pack:
    public-address: "mc.pelda.hu"   # vagy a publikus IP
    port: 8123
  ```

- **Saját webhost:** `mode: manual`, töltsd fel a generált zipet, és add meg az `url`-t.
  A csomag visszautasítása nem baj, csak annál a játékosnál a vanilla zene szól
  (`force: true`-val kötelezővé tehető).

## Build

```bat
F:\mc_server\plugin-src\CustomDiscs\build.bat
```

JDK 26 + a szerver `bundler\libraries\bukkit-26.1.2-R0.1-SNAPSHOT.jar` API jarja alapján fordít,
és a kész `build\CustomDiscs.jar`-t a `plugins\` mappába kell másolni (a build végén ki is írja).

## Ha valami nem megy

- **A cédé a vanilla zenét játssza:** nem léptél ki-be a szerverről, vagy a kliens nem fogadta el a
  csomagot (`/customdiscs pack` link elérhető-e a kliens gépéről?).
- **Csend a jukeboxban:** a resource packban a hang megvan, de a kliens nem töltötte be —
  F3+T (resource pack újratöltés), vagy ellenőrizd a kliens logját.
- **Túl hamar elhallgat / sokáig csendben marad:** rossz `length`. Vedd ki a configból, hogy a plugin
  olvassa ki a fájlból.
- **Konzol figyelmeztetés indulás után:** a szerver logja megírja, melyik cédénél mi a gond
  (hiányzó fájl, sikertelen konvertálás, sztereó hang).
