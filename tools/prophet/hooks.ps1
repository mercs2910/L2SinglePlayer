# Run by tools/party_combat/hooks.ps1 after the shared rules: narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$prophet = 'org.l2jmobius.gameserver.aibots.AiProphet'

# Puts a line of its own before the anchor: other groups may use the same one, so only the line itself tells that it is already there.
function Add-ProphetLine([string]$file, [string]$anchor, [string]$line) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($line)) { return }
    if ($s.IndexOf($anchor) -lt 0 -or $s.IndexOf($anchor) -ne $s.LastIndexOf($anchor)) { throw "Expected one '$anchor' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($anchor, "$line`n$anchor"), [Text.UTF8Encoding]::new($false))
}

$skill = 'mechanics/skill/Skill.java'
# What the skills do to those under Seal of Judgment.
Add-ProphetLine $skill "`t`tfor (WorldObject obj : targets)" "`t`tfinal var judged = $prophet.before(this, targets);"
Add-ProphetLine $skill "`t`t// Self Effect" "`t`t$prophet.after(caster, this, judged);"
# Final Verdict by the life of the target, the targets of both area strikes.
Add-ProphetLine $skill "`t`tif (hasEffectType(EffectType.DEATH_LINK))" "`t`tif ($prophet.verdict(_id)) return getPower(isPvP, isPvE) * $prophet.judged(target);"
Add-ProphetLine $skill "`t`t`t`tfinal List<WorldObject> result = " "`t`t`t`tif ($prophet.wave(_id)) return $prophet.wave(this, creature);"
$formulas = 'mechanics/stats/Formulas.java'
Add-ProphetLine $formulas "`t`tdamage = (skill != null) ? ((damage * ssBoost)" "`t`tdefence *= $prophet.pierce(attacker, target, skill);"
Add-ProphetLine $formulas "`t`t`t`t`tif (!info.getSkill().canBeStolen()" "`t`t`t`t`tif ($prophet.warded(target, info)) continue;"
$creature = 'entity/actor/Creature.java'
Add-ProphetLine $creature "`t`t// Auto attacks make you stand up." "`t`t$prophet.struck(this, attacker, skill, damageOverTime);"
Add-ProphetLine $creature "`t`t_status.setCurrentHp(newHp);" "`t`tnewHp = $prophet.recovered(this, getCurrentHp(), newHp);"
Add-ProphetLine $creature "`t`t_status.setCurrentCp(newCp);" "`t`tnewCp = $prophet.recovered(this, getCurrentCp(), newCp);"
Add-ProphetLine 'entity/actor/holders/creature/EffectList.java' "`t`t// Passive effects are treated specially." "`t`tif ($prophet.refused(info)) return;"

# Stock skills have got more ranks here and in the other groups: a route starts from the last one, whatever number the stock table names.
$path = Join-Path $GameSources 'data/xml/EnchantSkillTreeData.java'
$s = [IO.File]::ReadAllText($path)
$old = 'new EnchantSkillLearn(id, level, minskillLevel, baseLevel, name'
$last = 'SkillData.getInstance().getMaxLevel(id)'
$new = "new EnchantSkillLearn(id, level, minskillLevel == baseLevel ? $last : minskillLevel, $last, name"
if (-not $s.Contains($new)) {
    if ($s.IndexOf($old) -lt 0) { throw "Expected one '$old' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}
