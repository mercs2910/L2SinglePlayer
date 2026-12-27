# Run by tools/party_combat/hooks.ps1 after the shared rules: narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$healers = 'org.l2jmobius.gameserver.aibots.AiHealers'

# Puts a line of its own before the anchor: other groups may use the same one, so only the line itself tells that it is already there.
function Add-HealerLine([string]$file, [string]$anchor, [string]$line) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($line)) { return }
    if ($s.IndexOf($anchor) -lt 0 -or $s.IndexOf($anchor) -ne $s.LastIndexOf($anchor)) { throw "Expected one '$anchor' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($anchor, "$line`n$anchor"), [Text.UTF8Encoding]::new($false))
}

# Enlightenment and Divine Power belong to the healer, and the core counts a heal only by its target: the spell remembers who casts it.
$path = Join-Path $GameSources 'mechanics/skill/Skill.java'
$s = [IO.File]::ReadAllText($path)
$old = 'effect.onStart(info.getEffector(), info.getEffected(), info.getSkill());'
$new = "$healers.start(effect, info);"
if (!$s.Contains($new)) {
    if ($s.IndexOf($old) -lt 0 -or $s.IndexOf($old) -ne $s.LastIndexOf($old)) { throw "Expected one '$old' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}
Add-HealerLine 'entity/actor/stat/CreatureStat.java' "`t`tdouble value = initVal;" "`t`tif (stat == Stat.HEAL_EFFECT) initVal = $healers.outgoing(initVal);"
# The healing part of the Atonements, the shortened debuffs, the common reuse of both Invocations.
Add-HealerLine 'mechanics/skill/Skill.java' "`t`t// Self Effect" "`t`t$healers.landed(this, caster, targets);"
# With nobody to strike the core stops before the skill works at all, and the Atonements still heal.
Add-HealerLine 'entity/actor/Creature.java' "`t`t`tif ((targets == null) || targets.isEmpty())" "`t`t`tif (targets != null && targets.isEmpty()) $healers.landed(skill, this, targets);"
Add-HealerLine 'mechanics/skill/Skill.java' "`t`t`t`treturn result;" "`t`t`t`t$healers.narrow(this, creature, result);"
# Lord of Vampire and Eva's Replenishment.
Add-HealerLine 'entity/actor/Creature.java' "`t`t// Auto attacks make you stand up." "`t`t$healers.struck(this, damage, attacker, skill, damageOverTime);"
# Salvation gives everything back.
Add-HealerLine 'entity/actor/Playable.java' "`t`tif (isResurrectSpecialAffected())" "`t`t$healers.fallen(this);"
Add-HealerLine 'entity/actor/Player.java' "`t`trestoreExp(revivePower);" "`t`t$healers.revived(this, revivePower);"
