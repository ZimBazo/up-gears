Credits
=======

This mod ships no third-party art.

Runtime integrations (assets are read from the installed game/mods, never redistributed):

- Kill feed headshot marker — the vanilla skeleton face, sampled from
  `minecraft:textures/entity/skeleton/skeleton.png` (region 8,8..16,16). Resource packs restyle it
  for free.
- Kill feed weapon icons — read at runtime from the installed mods: Superb Warfare gun icons
  (`GunItem#getGunIcon`) and TaCZ per-gun HUD textures (`GunDisplayInstance#getHUDTexture`).
