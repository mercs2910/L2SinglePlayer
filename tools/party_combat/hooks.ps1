# Optional module callbacks. An unmodified AutoUse rotation and skill handling remain valid
# when the bot module is absent. Keep the same anchors on the Windows and Mac installers.
param([Parameter(Mandatory=$true)][string]$GameSources, [switch]$BeforeCombinedBuffs, [switch]$BeforeSpoiler, [switch]$BeforeSmith)
$ErrorActionPreference = "Stop"

function Add-CombatHook([string]$File, [string]$Id, [string]$Anchor, [string]$Inserted) {
    $path = Join-Path $GameSources $File
    $body = [IO.File]::ReadAllText($path)
    $newline = if ($body.Contains("`r`n")) { "`r`n" } else { "`n" }
    $insert = $Inserted.Replace("`r`n", "`n").TrimEnd().Replace("`n", $newline)
    if ($body.Contains("AIBOTS-HOOK $Id")) {
        if (!$body.Contains($insert)) { throw "[$Id] incompatible callback in $path" }
        return
    }
    $matchesAt = [regex]::Matches($body, $Anchor)
    if ($matchesAt.Count -ne 1) { throw "[$Id] expected one anchor in $path" }
    $at = $matchesAt[0].Index + $matchesAt[0].Length
    [IO.File]::WriteAllText($path, $body.Insert($at, $newline + $insert), [Text.UTF8Encoding]::new($false))
}

if (!$BeforeCombinedBuffs) {
    & (Join-Path $PSScriptRoot '../combined_buffs/hooks.ps1') -GameSources $GameSources
    if (!$BeforeSpoiler) {
        & (Join-Path $PSScriptRoot '../spoiler/hooks.ps1') -GameSources $GameSources
        if (!$BeforeSmith) { & (Join-Path $PSScriptRoot '../smith/hooks.ps1') -GameSources $GameSources }
    }
}

$skill = 'mechanics/skill/Skill.java'
Add-CombatHook $skill 'H25a' 'public class Skill\r?\n\{' @'
	public static volatile java.util.function.Consumer<BuffInfo> AIBOTS_EFFECT; // AIBOTS-HOOK H25a
'@
Add-CombatHook $skill 'H25b' 'effected\.getEffectList\(\)\.add\(info\);\r?\n\t\t\t\}' @'
			final var feedback = AIBOTS_EFFECT; // AIBOTS-HOOK H25b
			if ((feedback != null) && effector.isPlayer() && effected.isMonster() && isContinuous() && hasNegativeEffect())
			{
				feedback.accept(info);
			}
'@
$use = 'taskmanagers/AutoUseTaskManager.java'
Add-CombatHook $use 'H26a' 'public class AutoUseTaskManager\r?\n\{' @'
	public static volatile java.util.function.BiFunction<Player, Skill, Skill> AIBOTS_SKILL; // AIBOTS-HOOK H26a
'@
Add-CombatHook $use 'H26b' 'player\.getAutoUseSettings\(\)\.incrementSkillOrder\(\);' @'
						final var choose = AIBOTS_SKILL; // AIBOTS-HOOK H26b
						if ((choose != null) && (pet == null) && target.isMonster())
						{
							skill = choose.apply(player, skill);
							if (skill == null)
							{
								continue SKILLS;
							}
						}
'@
$creature = 'entity/actor/Creature.java'
Add-CombatHook $creature 'H27a' 'public abstract class Creature extends WorldObject\r?\n\{' @'
	public static volatile java.util.function.BiPredicate<Creature, Creature> AIBOTS_SPARE; // AIBOTS-HOOK H27a
'@
Add-CombatHook $creature 'H27b' '// Launch a simple attack against the additional target\.' @'
					final var spare = AIBOTS_SPARE; // AIBOTS-HOOK H27b
					if ((spare != null) && isPlayable() && obj.isMonster() && spare.test(this, obj))
					{
						continue;
					}
'@
# Owner 27.12: everybody is shown with the race of the class. Earlier local builds disguised Annie as a human and Auriel as an elf.
$info = Join-Path $GameSources 'network/serverpackets/CharInfo.java'
$body = [IO.File]::ReadAllText($info)
$plain = [regex]::Replace($body, "\t\t// Local: the captain's brigade[^\n]*\n\t\tfinal boolean annie[^\n]*\n\t\tfinal boolean auriel[^\n]*\n", '')
$plain = $plain.Replace('annie ? 0 : auriel ? 1 : _player.getRace()', '_player.getRace()').Replace('annie ? 0 : auriel ? 25 : _player.getBaseClass()', '_player.getBaseClass()')
if ($plain -match '\b(annie|auriel)\b') { throw "Unexpected appearance override in $info" }
if ($plain -ne $body) { [IO.File]::WriteAllText($info, $plain, [Text.UTF8Encoding]::new($false)) }
# Owner 27.12: MaxBuffAmount is for buffs only, songs and dances have MaxDanceAmount places of their own.
$effects = Join-Path $GameSources 'entity/actor/holders/creature/EffectList.java'
$body = [IO.File]::ReadAllText($effects)
if (!$body.Contains('AIBOTS-HOOK H28')) {
    foreach ($pair in @(
        @('final int totalBuffs = getBuffCount() + getDanceCount();', 'final int totalBuffs = getBuffCount(); // AIBOTS-HOOK H28'),
        @('if (((totalBuffs >= maxTotalBuffs) && !skill.isHealingPotionSkill()) ||', 'if ((!skill.isDance() && (totalBuffs >= maxTotalBuffs) && !skill.isHealingPotionSkill()) ||'),
        @('if (skill.isDance() && (currentDances >= maxDances) && !buffInfo.getSkill().isDance())', 'if (skill.isDance() != buffInfo.getSkill().isDance())'))) {
        if ($body.IndexOf($pair[0]) -lt 0 -or $body.IndexOf($pair[0]) -ne $body.LastIndexOf($pair[0])) { throw "[H28] expected one '$($pair[0])' in $effects" }
        $body = $body.Replace($pair[0], $pair[1])
    }
    [IO.File]::WriteAllText($effects, $body, [Text.UTF8Encoding]::new($false))
}
