# Optional module callbacks. An unmodified AutoUse rotation and skill handling remain valid
# when the bot module is absent. Keep the same anchors on the Windows and Mac installers.
param([Parameter(Mandatory=$true)][string]$GameSources, [switch]$BeforeCombinedBuffs, [switch]$BeforeSpoiler, [switch]$BeforeSmith, [switch]$BeforeFamilies, [switch]$BeforePartyPets, [switch]$BeforePartyPotions, [string]$Family,
      [ValidateSet('H36', 'H41')][string]$ArtisanPlayer, [switch]$BeforeNavigation)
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

function Set-PartyExperience {
    # Lu4 party totals for 1..9 eligible players. Keep the existing level weights and rate settings.
    $path = Join-Path $GameSources 'entity/groups/Party.java'
    $body = [IO.File]::ReadAllText($path)
    $old = '1.0, 1.10, 1.20, 1.30, 1.40, 1.50, 2.0, 2.10, 2.20'
    $new = '1.0, 1.10, 1.25, 1.40, 1.50, 1.80, 2.10, 2.40, 2.70'
    $table = [regex]::Matches($body, 'double\[\] BONUS_EXP_SP\s*=\s*\{\s*([^{}]+?)\s*\};')
    if ($table.Count -ne 1) { throw "[H38] Expected one party XP/SP table in $path" }
    $values = $table[0].Groups[1]
    if ($values.Value -eq $new) { return }
    if ($values.Value -ne $old) { throw "[H38] Unexpected party XP/SP multipliers in $path" }
    $body = $body.Remove($values.Index, $values.Length).Insert($values.Index, $new)
    [IO.File]::WriteAllText($path, $body, [Text.UTF8Encoding]::new($false))
}

# Only check.py requests these versions in its temporary copies. Setup 09 applies the hooks itself later.
# Read the literal anchors and replacements as data. Never execute the installer to prepare a trial build.
function Set-ArtisanPlayer {
    $path = Join-Path $GameSources 'entity/actor/Player.java'
    $body = [IO.File]::ReadAllText($path)
    $hooked = $body.Contains('AIBOTS-HOOK H41')
    if (!$hooked -and $ArtisanPlayer -eq 'H36') { return }
    $setup = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../../setup/09_build_bots.ps1'))
    $rules = [regex]::Matches($setup, '(?m)^[ \t]*Apply-Hook \$rewardPlayer ''(H(?:36[ab]|41[a-e]))'' ''([^'']+)'' ''([^'']+)''\r?$')
    if (($rules | ForEach-Object { $_.Groups[1].Value }) -join ',' -cne 'H36a,H36b,H41a,H41b,H41c,H41d,H41e') {
        throw '[H41] Unexpected Player hooks in setup/09_build_bots.ps1'
    }
    # A checkout may already have H41 while its installed JAR still has H36. Accept only a lossless round trip.
    $base = [regex]::Replace($body, '(?m)^\t+[^\r\n]*// AIBOTS-HOOK H41(?:[ab]\r?\n|[cde]\r?\n\t+\{ AIBOTS_HAUL\.accept[^\r\n]+\}\r?\n)', '')
    $current = $base
    foreach ($rule in $rules) {
        $id = $rule.Groups[1].Value
        if ($id.StartsWith('H36') -and $current.Contains("AIBOTS-HOOK $id")) { continue }
        $anchor = $rule.Groups[2].Value
        if ([regex]::Matches($current, $anchor).Count -ne 1) { throw "[$id] expected one anchor in $path" }
        $current = [regex]::Replace($current, $anchor, $rule.Groups[3].Value)
    }
    if ($hooked -and $current -cne $body) { throw "[H41] incompatible callback in $path" }
    $target = if ($ArtisanPlayer -eq 'H41') { $current } else { $base }
    if ($target -cne $body) { [IO.File]::WriteAllText($path, $target, [Text.UTF8Encoding]::new($false)) }
}

if ($ArtisanPlayer) { Set-ArtisanPlayer }
if (!($BeforeCombinedBuffs -or $BeforeSpoiler -or $BeforeSmith -or $BeforeFamilies -or $BeforePartyPets -or $BeforePartyPotions -or $BeforeNavigation)) {
    . (Join-Path $PSScriptRoot 'navigation.ps1')
}

if (!$BeforeCombinedBuffs) {
    & (Join-Path $PSScriptRoot '../combined_buffs/hooks.ps1') -GameSources $GameSources
    if (!$BeforeSpoiler) {
        & (Join-Path $PSScriptRoot '../spoiler/hooks.ps1') -GameSources $GameSources
        if (!$BeforeSmith) {
            & (Join-Path $PSScriptRoot '../smith/hooks.ps1') -GameSources $GameSources
            if (!$BeforeFamilies) {
                # Owner 27.12: no upper limit for the effects of players, bots and their servants, monsters keep MaxAbnormalStateSuccessRate.
                $formulas = Join-Path $GameSources 'mechanics/stats/Formulas.java'
                $body = [IO.File]::ReadAllText($formulas)
                if (!$body.Contains('AIBOTS-HOOK H29')) {
                    foreach ($pair in @(
                        @('traitMod > 0 ? Math.clamp(rate, skill.getMinChance(), skill.getMaxChance()) : 0;', 'traitMod > 0 ? Math.clamp(rate, skill.getMinChance(), attacker.isPlayable() ? 100 : skill.getMaxChance()) : 0; // AIBOTS-HOOK H29'),
                        @('final double finalRate = Math.clamp(rate, skill.getMinChance(), skill.getMaxChance());', 'final double finalRate = Math.clamp(rate, skill.getMinChance(), 100); // A cubic is always of a player.'))) {
                        if ($body.IndexOf($pair[0]) -lt 0 -or $body.IndexOf($pair[0]) -ne $body.LastIndexOf($pair[0])) { throw "[H29] expected one '$($pair[0])' in $formulas" }
                        $body = $body.Replace($pair[0], $pair[1])
                    }
                    [IO.File]::WriteAllText($formulas, $body, [Text.UTF8Encoding]::new($false))
                }
                # The core cut the fraction off before it multiplied by ten: a bonus of 1.5 to the magic critical rate gave 1.
                $stat = Join-Path $GameSources 'entity/actor/stat/CreatureStat.java'
                $body = [IO.File]::ReadAllText($stat)
                $cut = 'int val = (int) calcStat(Stat.MCRITICAL_RATE, 1, target, skill) * 10;'
                $whole = 'int val = (int) (calcStat(Stat.MCRITICAL_RATE, 1, target, skill) * 10); // AIBOTS-HOOK H30'
                if (!$body.Contains($whole)) {
                    if ($body.IndexOf($cut) -lt 0) { throw "[H30] expected '$cut' in $stat" }
                    [IO.File]::WriteAllText($stat, $body.Replace($cut, $whole), [Text.UTF8Encoding]::new($false))
                }
                foreach ($name in @('bards', 'knights', 'healers', 'prophet', 'orcs')) {
                    $own = Join-Path $PSScriptRoot "../$name/hooks.ps1"
                    if ((!$Family -or $Family -eq $name) -and (Test-Path $own)) { & $own -GameSources $GameSources }
                }
                if (!$BeforePartyPets) {
                    # Keep the owner's stock PartySpelled and PetInfo. Only other party members get PET1.
                    Add-CombatHook 'entity/actor/holders/creature/EffectList.java' 'H31a' 'summonOwner\.sendPacket\(ps\);' @'
							if (summonOwner.getSummon() == _owner) org.l2jmobius.gameserver.aibots.AiPartyPets.update(summonOwner); // AIBOTS-HOOK H31a
'@
                    Add-CombatHook 'entity/actor/Player.java' 'H31b' '_summon = summon;' @'
		if (summon == null) org.l2jmobius.gameserver.aibots.AiPartyPets.update(this); // AIBOTS-HOOK H31b
'@
                    Add-CombatHook 'entity/groups/Party.java' 'H31c' '// update partySpelled' @'
		org.l2jmobius.gameserver.aibots.AiPartyPets.refresh(this); // AIBOTS-HOOK H31c
'@
                    Add-CombatHook 'entity/groups/Party.java' 'H31d' 'refreshPartyEffectIcons\(\);' @'
		org.l2jmobius.gameserver.aibots.AiPartyPets.refresh(this); // AIBOTS-HOOK H31d
'@
                    if (!$BeforePartyPotions) {
                        Set-PartyExperience
                        # The drinker keeps the short-buff slot. Party members need the timed effect in PartySpelled.
                        Add-CombatHook 'entity/actor/holders/creature/EffectList.java' 'H32' 'shortBuffStatusUpdate\(info\);' @'
							if ((ps != null) && !isSummon && !info.isRemoved() && (info.getTime() > 0)) // AIBOTS-HOOK H32
							{
								ps.addSkill(info);
							}
'@
                    }
                }
            }
        }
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
