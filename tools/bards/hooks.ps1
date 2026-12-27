# Run by tools/party_combat/hooks.ps1 after the shared rules: narrowly anchored edits, an unknown source fails visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$bards = 'org.l2jmobius.gameserver.aibots.AiBards'

# Puts a line of its own before the anchor: other groups may use the same one, so only the line itself tells that it is already there.
function Add-BardLine([string]$file, [string]$anchor, [string]$line) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    if ($s.Contains($line)) { return }
    if ($s.IndexOf($anchor) -lt 0 -or $s.IndexOf($anchor) -ne $s.LastIndexOf($anchor)) { throw "Expected one '$anchor' in $path" }
    [IO.File]::WriteAllText($path, $s.Replace($anchor, "$line`n$anchor"), [Text.UTF8Encoding]::new($false))
}

# The symphonies and the blade dances leave out 12% of the armour.
Add-BardLine 'mechanics/stats/Formulas.java' "`t`tdamage = (skill != null) ? ((damage * ssBoost)" "`t`tdefence *= $bards.pierce(skill);"
# The rhythms and dances around the bard take no more than the skill says.
Add-BardLine 'mechanics/skill/Skill.java' "`t`t`t`treturn result;" "`t`t`t`t$bards.nearest(this, creature, result);"
# Song of Purification and Dance of Berserker: not twice within two minutes on the same player.
Add-BardLine 'mechanics/skill/Skill.java' "`t`tif (effected.isInvulAgainst(_id, _level))" "`t`tif (!$bards.fresh(this, effected)) return;"
# Whoever stood as a stone to the end resists the next one.
Add-BardLine 'mechanics/skill/BuffFinishTask.java' "`t`t`t`t`tremoveBuffInfo(info);" "`t`t`t`t`t$bards.ended(info);"
# Deadly Strike takes the place of Power Strike: it goes, and nobody offers it again.
Add-BardLine 'entity/actor/Player.java' "`t`tfinal Skill oldSkill = addSkill(newSkill);" "`t`tif ($bards.outgrown(this, newSkill)) return null;"
Add-BardLine 'data/xml/SkillTreeData.java' "`t`t`tfinal Skill oldSkill = existingSkills.get(skill.getSkillId());" "`t`t`tif ($bards.outgrown(skill.getSkillId(), existingSkills)) continue;"
Add-BardLine 'data/xml/SkillTreeData.java' "`t`treturn result.values();" "`t`t$bards.settle(result);"
