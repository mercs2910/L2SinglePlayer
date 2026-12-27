# Chained after tools/combined_buffs/hooks.ps1 by tools/party_combat/hooks.ps1: the same narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$spoiler = 'org.l2jmobius.gameserver.aibots.AiSpoiler'

function Set-SpoilerRule([string]$file, [string]$old, [string]$new) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($new)) { return }
    if ($s.IndexOf($old) -lt 0 -or $s.IndexOf($old) -ne $s.LastIndexOf($old)) { throw "Expected one '$old' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}

$skill = 'mechanics/skill/Skill.java'
# One toss for the party: the coin itself has no effects, its whole target list gets the same side.
Set-SpoilerRule $skill 'activateSkill(caster, null, targets);' "$spoiler.toss(this).activateSkill(caster, null, targets);"
Set-SpoilerRule $skill 'result = handler.getTargetList(this, creature, onlyFirst, target);' "result = $spoiler.nearest(this, creature, onlyFirst, handler.getTargetList(this, creature, onlyFirst, target));"
Set-SpoilerRule 'entity/actor/Creature.java' '_effectList.stopEffectsOnAction();' "$spoiler.act(this); _effectList.stopEffectsOnAction();"

$formulas = 'mechanics/stats/Formulas.java'
foreach ($blow in @('((77 * (power + (attacker.getPAtk(target) * ssboost))) / defence);', '((77 * (skill.getPower(isPvP, isPvE) + attacker.getPAtk(target))) / defence) * ssboost;')) {
    Set-SpoilerRule $formulas "baseMod = $blow" "baseMod = $spoiler.ambush(attacker) * $blow"
}
Set-SpoilerRule $formulas 'damage *= calcAttackTraitBonus(attacker, target);' "damage *= calcAttackTraitBonus(attacker, target) * $spoiler.ambush(attacker);"
Set-SpoilerRule $formulas '((skillTime / attacker.getPAtkSpd()) * 300);' "((skillTime / attacker.getPAtkSpd()) * 300 * $spoiler.castTime(attacker));"
