<div align="center">
  <img src="screenshots/icon.png" alt="AniDroid Logo" width="110" />
  <h1>AniDroid</h1>
  <p><strong>App liviana de Android para buscar, ver y descargar anime desde distintas fuentes, con reproductor integrado y enfoque en subtítulos en español.</strong></p>

  <p>
    <a href="https://github.com/marcospeder4/anidroid/releases">
      <img src="https://img.shields.io/github/v/release/marcospeder4/anidroid?style=flat-square&color=7C4DFF&label=Release" alt="Latest Release" />
    </a>
    <img src="https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android Kotlin" />
    <img src="https://img.shields.io/badge/Player-ExoPlayer%20Media3-00B0FF?style=flat-square" alt="ExoPlayer" />
  </p>

  <p>
    <a href="#-características">Características</a> •
    <a href="#-capturas">Capturas</a> •
    <a href="#-fuentes">Fuentes</a> •
    <a href="#-instalación">Instalación</a> •
    <a href="#-compilar-desde-el-código">Compilar</a>
  </p>
</div>

---

## Características

- **Búsqueda unificada** desde múltiples fuentes en una interfaz minimalista en modo oscuro (Jetpack Compose).
- **Reproductor nativo (ExoPlayer / Media3)** con soporte para streams directos y `.m3u8`.
- **Pantalla completa inmersiva** con rotación automática y botón rápido para alternar entre *Ajustar* y *Zoom*.
- **Subtítulos** con cambio en tiempo real sin perder el minuto de reproducción + **traducción automática experimental a español**.
- **Descargas integradas** (descarga directa para enlaces `.mp4` o menú de servidores externos según la fuente).

---

## Capturas

<div align="center">
  <table>
    <tr>
      <td align="center">
        <img src="screenshots/home.png" alt="Búsqueda" width="220" /><br />
        <sub><b>Búsqueda y fuentes</b></sub>
      </td>
      <td align="center">
        <img src="screenshots/episodes.png" alt="Episodios" width="220" /><br />
        <sub><b>Lista de episodios</b></sub>
      </td>
      <td align="center">
        <img src="screenshots/player.png" alt="Reproductor" width="220" /><br />
        <sub><b>Reproductor y subtítulos</b></sub>
      </td>
    </tr>
  </table>
</div>

> *Tip: podés grabar un GIF corto mostrando el flujo (buscar → elegir episodio → reproducir) y ponerlo arriba de la tabla con `<img src="screenshots/demo.gif" width="260" />`.*

---

## Fuentes

| Fuente | Idioma / Contenido | Estado |
| :--- | :--- | :--- |
| **TioAnime** | Sub-ES | Estable |
| **AnimeFLV** | Sub-ES | Intermitente (puede dar HTTP 522 por Cloudflare) |
| **Miruro** | Sub / Dub (EN) + auto-traducción ES | Estable |
| **JKAnime** | Sub-ES | Experimental |

---

## Instalación

1. Andá a la sección de **[Releases](https://github.com/marcospeder4/anidroid/releases)**.
2. Descargá el último archivo `.apk`.
3. Instalalo en tu celular Android (habilitando *orígenes desconocidos* si el sistema lo solicita).

---

## Compilar desde el código

```bash
git clone [https://github.com/marcospeder4/anidroid.git](https://github.com/marcospeder4/anidroid.git)
cd anidroid
