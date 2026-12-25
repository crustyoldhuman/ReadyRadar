<h1 align="center">
<img width="100" alt="ReadyRadarIcon" src="https://github.com/user-attachments/assets/d8071982-ee06-44a5-bc8c-a5a001f41151" />
<p align=center>ReadyRadar is so ready to show you the radar</p>
</h1>
<p align=center>
<img width="220" src="https://github.com/user-attachments/assets/3deef947-1b80-47a1-8b0e-77fb9fce325d" />
<img width="220" src="https://github.com/user-attachments/assets/69448134-bdb5-43d9-a198-db94b7694c2a" />
<img width="220" src="https://github.com/user-attachments/assets/93330ab8-f1ae-44a7-89ad-499a50d74fc4" />
</p>

## What is ReadyRadar?

ReadyRadar is a free weather radar app built directly on publicly funded weather data—with zero pop-up ads, bloated news feeds, sluggish web views, or stalkerish telemetry.

Zoom out to watch weather move across the U.S. (including Alaska and Hawaii) with future radar forecasts. Zoom in close and it automatically blends into sharp, local NEXRAD radar decoded straight on your phone—or live surface wind arrows—without getting in your way.

## Why It’s Different

ReadyRadar was built from scratch to feel like a paid app while running 100% on your phone with no middleman servers:

* **Hand-Built Offline U.S. Map:** Instead of paying for Google Maps or settling for cluttered free tiles, ReadyRadar includes a custom ~37 MB offline map compiled from official U.S. Census and public map data—over 32,000 cities and towns, 15,000+ highways, counties, rivers, lakes, and terrain. It loads instantly, looks sharp in Light, Dark, and Satellite themes, and never triggers the loading icon.
* **Custom Satellite View:** Bundles a custom offline satellite view of the entire U.S. so zoomed-out maps load immediately, then smoothly fades into crisp, high-res USGS satellite photos when you zoom in close, with clean coastal borders.
* **Clean, Broadcast-Style Radar:** Raw government radar feeds are noisy and use clashing colors between live scans and forecasts. ReadyRadar cleans up static clutter, filters out false hail speckles, smooths blocky edges, and puts every radar mode on one clean, easy-to-read color scale.
* **True Local Radar on Your Phone:** When you zoom in, ReadyRadar pulls raw 250 m radar scans directly from the nearest official U.S. weather radar tower and decodes them right on your device for crisp storm detail.
* **Built to Feel Snappy:** Uses a custom 30 Hz compass that stays silky smooth while turning and uses zero power when standing still, preloads nearby radar towers in the direction you pan, and manages cache automatically so it stays fast and light.

## Quick-Start Guide

Open ReadyRadar and it immediately plays a live national **Precipitation** loop—no login screens, no setup wizards, no hoops.

* **Zoom In for Local Detail:** Pinch and drag like any map. Zoom in close and ReadyRadar automatically crossfades from national radar into high-res **Local** radar or **Wind** arrows.
* **Quick Zoom Jump:** Tap the **USA / City Skyline** button on the side toolbar to jump straight between the national view and local zoom.
* **Save Favorite Spots:** Press and hold anywhere on the map to drop a pin, pick a color, and save that spot (including your zoom level) to the **Saved Locations** menu at the top.
* **Scrub Through Time:** Use the bottom bar to play/pause, drag through past and future radar, or switch between **Loop Past**, **Loop Future**, and **Loop All**.

## Features & Controls

### National & Local Radar
ReadyRadar automatically picks the closest weather radar tower as you pan around—no manual tower hunting required.

* **National (Zoomed Out)**
  * **Precipitation:** Looping radar across the continental U.S., Alaska, and Hawaii, plus simulated future radar up to 3 hours ahead (continental U.S.).
  * **Live Frame:** A single, clutter-free live radar snapshot with a countdown to the next update.
* **Local (Automatic When Zoomed In)**
  * **Precipitation:** High-resolution 250 m local radar straight from nearby NEXRAD towers, smoothly handing off to future radar when you scrub forward.
  * **Wind:** Surface wind arrows showing speed and direction across 5 speed levels, working across both past and future timestamps.
  * **Hail & Debris:** Dual-pol radar filtered against active rainfall to help highlight hail cores and possible tornado debris.

### Playback & Settings
* **Timeline Scrubber:** Drag directly across the bar to step through frames. Past and future frames are clearly separated.
* **Loop Modes:** Switch between **Loop Past**, **Loop Future**, and **Loop All**.
* **Custom Loop Length:** Open **Settings** (`⋮` top-left) to pick how many past frames (4–16) and future forecast frames (2–12, up to +3 hours) you want loaded.
* **Auto Refresh:** Updates automatically every 60 seconds, or tap refresh anytime for the latest scan.
 
<p align=center><img width="220" src="https://github.com/user-attachments/assets/d3647f82-f450-4002-beb0-d11712038e49" /></p>

### Map Themes
Tap the **Theme** button on the side toolbar to switch between
* **Light:** Clean daytime map with clear highways, cities, rivers, and terrain.
* **Dark:** Low-glare night map that makes storms stand out.
* **Satellite:** Offline U.S. satellite overview blending into high-res USGS imagery up close.

### Saved Locations
* **Drop a Pin:** Long-press anywhere on the map, give it a name, and pick from 12 pin colors.
* **Fast Jump:** Tap **Saved Locations** at the top—or press and slide straight down in one motion to pick a spot and fly right to it.
* **Quick Edit:** Tap **Edit Locations** in the menu to rename, recolor, or delete pins inline.
<p align=center><img width="220" src="https://github.com/user-attachments/assets/c42149c0-dd6b-4530-9f56-6892493a498f" /></p>


### Customizable Controls
* **Left or Right Handed:** Flip the side toolbar and bottom bar alignment between **Left** and **Right** in Settings.
* **Moveable Toolbar:** Long-press the handle at the top of the side toolbar and drag it up or down to wherever your thumb naturally rests.
* **GPS & Compass:** Tap the target button to center on your location and show which direction you're facing.
* **Color Legend:** Tap the top-right legend button anytime to check the color scale for Rain/Snow, Wind, or Hail & Debris.

## Data Sources

ReadyRadar connects straight to free, public weather and map sources—no middleman servers, no tracking, and no API keys:

* **NOAA / National Weather Service:** National composite radar.
* **AWS Open Data (NEXRAD):** Raw local 250 m weather radar scans.
* **Iowa Environmental Mesonet (IEM):** Live MRMS radar, future HRRR forecast radar, and radar tower locations.
* **Open-Meteo:** Surface wind speed and direction data.
* **USGS The National Map:** Public-domain satellite imagery.
* **Natural Earth & U.S. Census Bureau:** Map shapes, roads, and city data used to build the offline map.

## How It's Made

For anyone checking out the code:
* Written in **Kotlin** with **Jetpack Compose** and **MapLibre GL Android**.
* Bundles two custom **PMTiles** archives (`usa_mapassets.pmtiles` for offline vector maps and `usa_sat.pmtiles` for offline national satellite imagery) plus offline fonts.
* Decodes raw binary NEXRAD Level 3 radar files directly in Kotlin—no AWS SDK or backend server needed.
* Cleans and smooths incoming national/forecast tiles once before saving them to an on-device cache.

## Requirements & Installation

* **Device:** Android phone or tablet running Android 10 or above
* **Permissions:**
  * **Internet:** Needed to fetch live radar, forecasts, wind, and zoomed-in satellite tiles.
  * **Location (Optional):** Only used if you want GPS centering and compass heading.
* **Install:** Grab the latest `.apk` from the **Releases** page <a href="https://github.com/crustyoldhuman/ReadyRadar/releases">here</a> or clone the repo and build it in Android Studio.

## Usage & Licensing

ReadyRadar is free and open source. Check the `LICENSE` file in this repository for the legal stuff.

## Other Apps by crustyoldhuman

<h3><p align=center>FeelFile Emotion Logger</h3></p>
Android app. If you struggle with emotions in any way, try logging them every day with FeelFile. It's like FitBit, but for your emotions:

  * GitHub: https://github.com/crustyoldhuman/FeelFile
    
<p align=center><img width="150" src="https://github.com/user-attachments/assets/608b7259-1888-465c-9c5f-b8195f1447cb" /></p>

<h3><p align=center>SkyPeek</h3></p>
Windows 10/11. A fully featured, compact, efficient, and privacy-respecting weather app that lives right in your Windows system tray.

  * GitHub: https://github.com/crustyoldhuman/SkyPeek
  * Microsoft Store: https://apps.microsoft.com/detail/9pk6cb35bsgd

<p align=center><img height="175" src="https://github.com/user-attachments/assets/9988126a-3bcc-48c0-ad01-afd7648da16e" /></p>

<h3><p align=center>ProperDim</h3></p>
Windows 10/11. A tiny-but-mighty Windows screen brightness management and automation utility for non-DDC screens (HD TVs, janky monitors, etc.) with a scheduler, hotkeys, and custom minimum brightness.

  * GitHub: https://github.com/crustyoldhuman/ProperDim
  * Microsoft Store: https://apps.microsoft.com/detail/9p4lhj799hxm

<p align=center><img height="175" src="https://github.com/user-attachments/assets/347adefa-d289-4479-887b-3b9f50ac7bb7" /></p>

<h3><p align=center>Rapt Video Player</h3></p>
Windows 10/11. A lightweight video player for Windows and the web.

  * GitHub: https://github.com/crustyoldhuman/Rapt
  * Microsoft Store: https://apps.microsoft.com/detail/9P074TF9RTJ2
  * Try in Browser: https://crustyoldhuman.github.io/Rapt/RaptVideoPlayer.html

<p align=center><img height="175" src="https://github.com/user-attachments/assets/7dcf7c16-474f-4229-a1db-9499117c6a31" /></p>

---
*ReadyRadar was created with love by [crustyoldhuman](https://github.com/crustyoldhuman)*
