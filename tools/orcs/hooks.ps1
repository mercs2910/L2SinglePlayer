# Run by tools/party_combat/hooks.ps1 after the shared rules: narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$orcs = 'org.l2jmobius.gameserver.aibots.AiOrcs'

# Puts a line of its own beside the anchor, which stays whole for the other groups. Player.java and Creature.java carry CRLF.
function Add-OrcLine([string]$file, [string]$anchor, [string]$line, [switch]$After) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($line)) { return }
    $found = [regex]::Matches($s, [regex]::Escape($anchor.Replace("`r`n", "`n")).Replace('\n', '\r?\n'))
    if ($found.Count -ne 1) { throw "Expected one '$anchor' in $path" }
    $nl = if ($s.Contains("`r`n")) { "`r`n" } else { "`n" }
    $s = if ($After) { $s.Insert($found[0].Index + $found[0].Length, "$nl$line") } else { $s.Insert($found[0].Index, "$line$nl") }
    [IO.File]::WriteAllText($path, $s, [Text.UTF8Encoding]::new($false))
}

$skill = 'mechanics/skill/Skill.java'
# The nearest 8-20 of a seal, the chain of the Curse.
Add-OrcLine $skill "`t`t`t`treturn result;" "`t`t`t`tif ($orcs.picks(this) && !onlyFirst && (result != null)) return $orcs.targets(this, creature, result);"
# The rituals, the Curse, the Gate Chant and the two locks: what no stock effect does.
Add-OrcLine $skill "`t`tfor (WorldObject obj : targets)" "`t`ttargets = $orcs.used(caster, this, targets);"
Add-OrcLine $skill "`t`tif (effected.isInvulAgainst(_id, _level))" "`t`t$orcs.replace(this, effected);"

# Chant of Revenge: any damage, not only a melee hit. The returned one enters below these two and is not returned again.
$creature = 'entity/actor/Creature.java'
$before = "`t`tfinal double beforeRhythm = org.l2jmobius.gameserver.aibots.AiRhythms.beforeDamage(this, attacker);`n`t`t"
$after = "`n`t`tif (beforeRhythm > 0) org.l2jmobius.gameserver.aibots.AiRhythms.reflect(this, attacker, beforeRhythm, amount);"
foreach ($hit in @(@('reduceCurrentHp(amount, attacker, true, false, skill);', 'hit'), @('reduceCurrentHp(amount, attacker, !skill.isToggle(), true, skill);', 'over time'))) {
    Add-OrcLine $creature "$before$($hit[0])" "`t`tfinal double beforeRevenge = $orcs.beforeDamage(this, attacker); // $($hit[1])"
    Add-OrcLine $creature "$before$($hit[0])$after" "`t`tif (beforeRevenge > 0) $orcs.reflect(this, attacker, beforeRevenge, amount); // $($hit[1])" -After
}

# Ritual of Preserve: the barrier, the faster casts, half of the burnt mana.
Add-OrcLine 'entity/actor/Player.java' "`t`tif (skill != null)`n`t`t{`n`t`t`tgetStatus().reduceHp(value, attacker, awake, isDOT, skill.isToggle(), skill.getDmgDirectlyToHP());" "`t`tvalue = $orcs.shielded(this, attacker, value);"
$formulas = 'mechanics/stats/Formulas.java'
Add-OrcLine $formulas "`tpublic static int calcAtkSpd(Creature attacker, Skill skill, double skillTime)`n`t{" "`t`tskillTime *= $orcs.castTime(attacker);" -After
Add-OrcLine $formulas "`t`tdamage = org.l2jmobius.gameserver.aibots.AiTanks.manaDamage(target, damage);" "`t`tdamage *= $orcs.manaDamage(target);" -After

# Unity of Pa'agrio.
$stat = 'entity/actor/stat/CreatureStat.java'
Add-OrcLine $stat "`t`tmpConsume = calcStat(Stat.MP_CONSUME, mpConsume, null, skill);" "`t`tmpConsume *= $orcs.unity(_creature, skill);"
$start = "(int) calcStat(Stat.MP_CONSUME, skill.getMpInitialConsume(), null, skill);"
Add-OrcLine $stat "`t`treturn skill == null ? 1 : $start" "`t`tif ((skill != null) && ($orcs.unity(_creature, skill) < 1)) return (int) (calcStat(Stat.MP_CONSUME, skill.getMpInitialConsume(), null, skill) * $orcs.unity(_creature, skill));"

# Gate Chant does not work in the first five minutes of a party.
Add-OrcLine 'entity/groups/Party.java' "`t`t_members.add(player);" "`t`t$orcs.joined(this, player);"
