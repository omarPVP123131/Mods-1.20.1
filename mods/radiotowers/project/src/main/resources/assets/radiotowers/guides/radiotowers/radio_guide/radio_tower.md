---
navigation:
  title: Torre de Radio (3D)
  parent: index.md
  position: 1
---

# Torre de Radio

## Construcción

Coloca el **Transmisor** como base, segmentos directamente encima y la **Punta** al final. Los segmentos usan un mástil central con travesaños para distinguir la estructura y hacer más claro cómo se apilan.

- Alcance inicial: **150 bloques**.
- Cada segmento conectado encima: **+80 bloques**.
- Punta en la parte superior: alcance total × **1.35**.
- Altura máxima: **128 segmentos** por defecto; se ajusta en `config/radiotowers-common.toml`.
- Los bloques deben estar apilados sin huecos. El transmisor tiene que estar encendido y contar con energía si esta opción está activa.

<GameScene zoom="4" interactive="true" background="#121920">
  <Block id="minecraft:stone_bricks" x="0" y="0" z="0" />
  <Block id="minecraft:stone_bricks" x="1" y="0" z="0" />
  <Block id="minecraft:stone_bricks" x="2" y="0" z="0" />
  <Block id="minecraft:stone_bricks" x="0" y="0" z="1" />
  <Block id="minecraft:stone_bricks" x="1" y="0" z="1" />
  <Block id="minecraft:stone_bricks" x="2" y="0" z="1" />
  <Block id="minecraft:stone_bricks" x="0" y="0" z="2" />
  <Block id="minecraft:stone_bricks" x="1" y="0" z="2" />
  <Block id="minecraft:stone_bricks" x="2" y="0" z="2" />
  <Block id="radiotowers:radio_transmitter" x="1" y="1" z="1" p:powered="true" />
  <Block id="radiotowers:antenna_segment" x="1" y="2" z="1" />
  <Block id="radiotowers:antenna_segment" x="1" y="3" z="1" />
  <Block id="radiotowers:antenna_segment" x="1" y="4" z="1" />
  <Block id="radiotowers:antenna_tip" x="1" y="5" z="1" />
  <BoxAnnotation color="#4de3a8" min="1 1 1" max="2 2 2">Transmisor base (50,000 FE)</BoxAnnotation>
  <BoxAnnotation color="#ff5c5c" min="1 5 1" max="2 6 2">Punta de Antena (x1.35)</BoxAnnotation>
  <IsometricCamera yaw="135" pitch="28" />
</GameScene>

Conecta cualquier cable o generador de energía FE (Forge Energy) al transmisor. La batería interna por defecto almacena **50,000 FE**; consume **10 FE/tick** más **2 FE/tick por segmento**, calculado cada segundo de juego. Sin suficiente energía la torre se apaga y deja de retransmitir. También puedes habilitar control por Redstone en la configuración.

Haz clic derecho en el transmisor para abrir la consola: cambia nombre/frecuencia, enciéndelo, explora audio, reproduce una pista o administra la cola. Las frecuencias válidas van de **88.0 a 108.0 MHz**; **91.1 MHz** se reserva para operadores.
