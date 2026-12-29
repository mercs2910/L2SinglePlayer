"""Gear and dyes of a class by level (research of 28.12: guides and forums, every id checked against the datapack), kb/tools/class_kits.json.

kb_class_gear.py calls merge(): class_gear.json gets "kits" (per 2nd profession: "tiers" - from a level the armor set, the weapon and its
special ability version, "dyes" - from a level the symbol ids) and the C / B rows of "class_plan" start with the research's best set and
weapon of the grade; the rest of the owner's table keeps its order, cheaper weapons and sets it did not name go to the end. The D row and
below, A and S stay the owner's. Symbols before the 2nd profession are left out: the profession change removes them."""

GRADE_OF = ((52, 'B'), (40, 'C'), (0, 'D'))


def set_of(sets, pieces):
    """The set id whose chest is among the pieces and which shares most parts with them, 0 - loose pieces."""
    fits = [(len(set(s['parts'].values()) & set(pieces)), -int(i), int(i)) for i, s in sets.items() if s['parts']['chest'] in pieces]
    return max(fits)[2] if fits else 0


def merge(out, src, gear, dyes):
    """@param gear id -> gear.json item, dyes symbol id -> (level, class ids it is allowed for)"""
    sets, plan = out['sets'], out['class_plan']
    by_id = {c['classId']: c for c in src['classes']}
    kits = {}

    def variant(sid, name):
        s = sets[str(sid)]
        return dict(name=name, set=sid, parts=[s['parts'][x] for x in ('chest', 'legs', 'head', 'gloves', 'feet') if x in s['parts']],
                    type=s['type'], grade=s['grade'], off=False)

    for cid, p in plan.items():
        cls = by_id[int(cid)]
        first = next(c for c in src['classes'] if int(cid) in c.get('to', ()))
        kinds = out['roles'][out['classes'][cid]]['weapons']
        mine = lambda t: [w for w in t['weapons'] if '(' not in w['name'] and gear[w['id']]['kind'] in kinds]
        tiers = []
        for t in [x for x in first['tiers'] if 20 <= x['from'] < 40] + cls['tiers']:
            w = (mine(t) or [None])[0]
            tiers.append({'from': t['from'], 'set': set_of(sets, t['armor'][0]['pieces']), 'weapon': w['id'] if w else 0, 'item': (w.get('item') or w['id']) if w else 0})
        best = {}
        for d in cls['dyes']:
            best.setdefault(d['from'], d['ids'])  # The first of a level is the main one.
        for level, ids in best.items():
            for i in ids:
                if i not in dyes or int(cid) not in dyes[i][1] or dyes[i][0] > level:
                    raise SystemExit('kits: %s %s: symbol %s is not allowed from level %s' % (cid, p['name'], i, level))
        kits[cid] = dict(tiers=tiers, dyes=[{'from': k, 'ids': best[k]} for k in sorted(best)])

        for grade in ('C', 'B'):
            row = p['grades'][grade]
            rows = sorted((t for t in cls['tiers'] if next(g for f, g in GRADE_OF if t['from'] >= f) == grade), key=lambda t: -t['from'])
            for n, t in enumerate(rows):
                a = t['armor'][0]
                sid = set_of(sets, a['pieces'])
                have = next((v for v in row['armor'] if v['set'] == sid), None) if sid else None
                if sid and (n == 0 or have is None):
                    if have is not None:
                        row['armor'].remove(have)
                        have['off'] = False
                    row['armor'].insert(0 if n == 0 else len(row['armor']), have or variant(sid, sets[str(sid)]['name'] + ' Set'))
                for m, w in enumerate(mine(t)):
                    v = next((v for v in row['weapons'] if w['id'] in v['ids']), None)
                    lead = n == 0 and m == 0
                    if v is None:
                        v = dict(ids=[w['id']], sa=[])
                        row['weapons'].append(v)
                    if w.get('item') and not any(w['id'] in x['ids'] and w['sa'] in x['sa'] for x in row['weapons']):
                        v['sa'].append(w['sa'])
                    if lead:
                        row['weapons'].remove(v)
                        row['weapons'].insert(0, v)
                        v['ids'] = [w['id']] + [i for i in v['ids'] if i != w['id']]
    out['kits'] = kits
