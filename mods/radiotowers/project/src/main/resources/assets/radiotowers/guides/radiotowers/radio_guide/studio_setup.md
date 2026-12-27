---
navigation:
  title: Estudio y Auto-Ducking
  parent: index.md
  position: 2
---

# Estudio de Transmisión

Coloca el **Micrófono de Estudio** cerca del transmisor. Cuando hablas por Simple Voice Chat, el **auto-ducking** baja la música local MP3/WAV/OGG/M4A y los streams de YouTube un **60%** automáticamente.

Simple Voice Chat debe estar instalado y activo en el servidor y en todos los clientes que quieran oír la radio. El micrófono debe estar en LIVE; clic derecho alterna LIVE/MUTE. Su alcance de captura predeterminado es 6 bloques. El ducking conserva el volumen bajo durante 700 ms después de cada paquete de voz.

Un **Altavoz 3D** debe estar encendido, sintonizado a la misma frecuencia que una torre/repetidor activo y ubicado dentro de la cobertura de esa red. El radio de escucha local predeterminado es 28 bloques. Sin altavoz, solo oyen jugadores con radio portátil/receptor encendido y sintonizado dentro de señal.

<GameScene zoom="5" interactive="true" background="#121920">
  <Block id="minecraft:smooth_stone" x="0" y="0" z="0" />
  <Block id="minecraft:smooth_stone" x="1" y="0" z="0" />
  <Block id="minecraft:smooth_stone" x="2" y="0" z="0" />
  <Block id="radiotowers:radio_speaker" x="0" y="1" z="0" />
  <Block id="radiotowers:studio_mic" x="1" y="1" z="0" p:live="true" />
  <Block id="radiotowers:radio_transmitter" x="2" y="1" z="0" p:powered="true" />
  <IsometricCamera yaw="145" pitch="22" />
</GameScene>

El volumen del altavoz se cambia con clic derecho (encender/apagar); Shift+clic derecho cambia su frecuencia en pasos de 0.5 MHz.
