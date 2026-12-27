# Chained after tools/spoiler/hooks.ps1 by tools/party_combat/hooks.ps1: the same narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$smith = 'org.l2jmobius.gameserver.aibots.AiSmith'

function Set-SmithRule([string]$file, [string]$old, [string]$new) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($new)) { return }
    if ($s.IndexOf($old) -lt 0 -or $s.IndexOf($old) -ne $s.LastIndexOf($old)) { throw "Expected one '$old' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}

$creature = 'entity/actor/Creature.java'
Set-SmithRule $creature 'makeTriggerCast(skill, target, false);' "makeTriggerCast($smith.next(this, skill), target, false);"
# The golem: one more enemy in front of it. The stock angle of anybody but a player is zero, the stock reach ends inside its own body.
Set-SmithRule $creature 'if (attackCountMax > 1)' "if ((attackCountMax > 1) || $smith.pair(this))"
Set-SmithRule $creature 'final int maxRadius = _stat.getPhysicalAttackRange();' "final int maxRadius = $smith.pair(this) ? $smith.REACH : _stat.getPhysicalAttackRange();"
Set-SmithRule $creature 'final int physicalAttackAngle = _stat.getPhysicalAttackAngle();' "final int physicalAttackAngle = $smith.pair(this) ? 120 : _stat.getPhysicalAttackAngle();"

$effects = 'entity/actor/holders/creature/EffectList.java'
Set-SmithRule $effects 'return hasBuffs() ? _buffs.size() - _hiddenBuffs.get()' "return hasBuffs() ? _buffs.size() - $smith.separate(_buffs) - _hiddenBuffs.get()"
Set-SmithRule $effects '!skill.is7Signs() && !doesStack(skill))' "!skill.is7Signs() && !$smith.separate(skill) && !doesStack(skill))"
Set-SmithRule $effects 'if (!buffInfo.isInUse())' "if (!buffInfo.isInUse() || $smith.separate(buffInfo.getSkill()))"
