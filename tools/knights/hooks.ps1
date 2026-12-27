# Run by tools/party_combat/hooks.ps1 after the shared rules: narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$knights = 'org.l2jmobius.gameserver.aibots.AiKnights'

# Puts a line of its own before the anchor: other groups may use the same one, so only the line itself tells that it is already there.
function Add-KnightLine([string]$file, [string]$anchor, [string]$line) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($line)) { return }
    if ($s.IndexOf($anchor) -lt 0 -or $s.IndexOf($anchor) -ne $s.LastIndexOf($anchor)) { throw "Expected one '$anchor' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($anchor, "$line`n$anchor"), [Text.UTF8Encoding]::new($false))
}

function Set-KnightText([string]$file, [string]$old, [string]$new) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($new)) { return }
    if ($s.IndexOf($old) -lt 0 -or $s.IndexOf($old) -ne $s.LastIndexOf($old)) { throw "Expected one '$old' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}

# Incredible Endurance grows with every trigger.
Add-KnightLine 'entity/actor/Creature.java' "`t`t`tif (skill.checkCondition(this, target, false))" "`t`t`tskill = $knights.next(this, skill);"
# The taunts around the tank reach no more than they say.
Add-KnightLine 'mechanics/skill/Skill.java' "`t`t`t`treturn result;" "`t`t`t`t$knights.nearest(this, creature, result);"
# Shield of Faith: not twice within two minutes on the same player.
Add-KnightLine 'mechanics/skill/Skill.java' "`t`tif (effected.isInvulAgainst(_id, _level))" "`t`tif (!$knights.fresh(this, effected)) return;"
# Shield Strike, Wisdom and Health take the place of the stock skills: those go, and nobody offers them again.
Add-KnightLine 'entity/actor/Player.java' "`t`tfinal Skill oldSkill = addSkill(newSkill);" "`t`tif ($knights.outgrown(this, newSkill)) return null;"
Add-KnightLine 'data/xml/SkillTreeData.java' "`t`t`tfinal Skill oldSkill = existingSkills.get(skill.getSkillId());" "`t`t`tif ($knights.outgrown(skill.getSkillId(), existingSkills)) continue;"
Add-KnightLine 'data/xml/SkillTreeData.java' "`t`treturn result.values();" "`t`t$knights.settle(result);"
# Royal Sacrifice and Shield of Faith: the tank who cast it takes the whole share.
Set-KnightText 'entity/actor/status/PlayerStatus.java' 'final Player caster = player.getTransferingDamageTo();' "final Player caster = $knights.bearer(player);"
Set-KnightText 'entity/actor/status/PlayerStatus.java' '(int) stat.calcStat(Stat.TRANSFER_DAMAGE_TO_PLAYER, 0, null, null)' "(int) $knights.share(stat.calcStat(Stat.TRANSFER_DAMAGE_TO_PLAYER, 0, null, null))"
Set-KnightText 'entity/actor/status/PlayerStatus.java' 'transferDmg / membersInRange' "$knights.split(player, transferDmg, membersInRange)"
# Heavy Armor Mastery softens magic criticals.
Add-KnightLine 'mechanics/stats/Formulas.java' "`t`t`tdamage *= attacker.calcStat(Stat.MAGIC_CRIT_DMG, 1, null, null);" "`t`t`tdamage *= $knights.magicCrit(target);"
