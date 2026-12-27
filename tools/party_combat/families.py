"""Groups of professions with own skills after Lu4: what belongs to whom, so that one can be built without the unfinished others."""
FAMILIES = {
    'bards': ('AiBards', ('Swordsinger', 'Bladedancer', 'Swordmuse', 'SpectralDancer')),
    'knights': ('AiKnights', ('HumanKnight', 'Paladin', 'DarkAvenger', 'ElvenKnight', 'TempleKnight', 'PalusKnight', 'ShillienKnight',
                              'PhoenixKnight', 'HellKnight', "Eva'sTemplar", 'ShillienTemplar')),
    'healers': ('AiHealers', ('Bishop', 'ElvenOracle', 'ElvenElder', 'ShillienOracle', 'ShillienElder', 'Cardinal', "Eva'sSaint", 'ShillienSaint')),
    'prophet': ('AiProphet', ('Cleric', 'Prophet', 'Hierophant')),
    'orcs': ('AiOrcs', ('OrcShaman', 'Warcryer', 'Overlord', 'Doomcryer', 'Dominator')),
}


def foreign(family, path):
    """The file belongs to another group than the one that is built alone. All of them together when no group is named."""
    if not family:
        return False
    return any(name != family and (path.stem.startswith(java) if path.suffix == '.java' else
                                   path.stem.lower() == name or path.stem in classes)
               for name, (java, classes) in FAMILIES.items())
