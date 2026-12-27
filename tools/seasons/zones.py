"""Export sea-level cuboids, subtract other volumes and dungeon approaches."""
from pathlib import Path
from xml.etree import ElementTree
zones = Path(__file__).resolve().parents[2] / 'server/game/data/zones'
for path in ['water.xml', 'custom_water.xml']:
    for zone in ElementTree.parse(zones / path).getroot().findall('zone'):
        ceiling, floor = int(zone.get('maxZ')), int(zone.get('minZ'))
        sea = path == 'water.xml' and zone.get('shape') == 'Cuboid' and -3785 <= ceiling < -3776
        if not sea and (ceiling < -3776 or floor > -3670):
            continue
        margin = 0 if sea else 64
        x,y = zip(*[(int(n.get('X')), int(n.get('Y'))) for n in zone.findall('node')])
        print(int(sea), min(x)-margin, min(y)-margin, max(x)+margin, max(y)+margin)
