# The same narrowly anchored edits run in a temporary source tree on macOS
# and during setup/09's build. An unknown source version must fail visibly.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$paired = 'org.l2jmobius.gameserver.aibots.AiCombined'
$rhythms = 'org.l2jmobius.gameserver.aibots.AiRhythms'
$group = 'org.l2jmobius.gameserver.aibots.AiPartyEffects'
$tanks = 'org.l2jmobius.gameserver.aibots.AiTanks'

function Set-BuffRule([string]$file, [string]$old, [string]$new) {
    $path = Join-Path $GameSources $file
    $s = [IO.File]::ReadAllText($path)
    $nl = if ($s.Contains("`r`n")) { "`r`n" } else { "`n" }
    $new = $new.Replace("`r`n", "`n").Replace("`n", $nl)
    if ($s.Contains($new)) { return }
    if ($s.IndexOf($old) -lt 0 -or $s.IndexOf($old) -ne $s.LastIndexOf($old)) {
        throw "Expected one '$old' in $path"
    }
    [IO.File]::WriteAllText($path, $s.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}

$player = 'entity/actor/Player.java'
Set-BuffRule $player 'addCustomSkill(newSkill);' @"
$group.learning(this, newSkill);
		addCustomSkill(newSkill);
"@
# Auto-use calls doCast directly. Require a party there too, before the caster pays HP.
Set-BuffRule $player 'if (!super.checkDoCastConditions(skill) || _observerMode)' "if (!super.checkDoCastConditions(skill) || _observerMode || !$group.allowed(skill.getId(), this, this))"
Set-BuffRule $player 'boolean isDisabled = false;' @"
if ($paired.replacement(this, skillId) != null) continue;
					boolean isDisabled = false;
"@
Set-BuffRule $player 'sendPacket(skillList);' @"
sendPacket(skillList);
				$paired.refresh(this);
"@
# Do not persist group-dependent effects as self-buffs on the next login.
Set-BuffRule $player '// Do not save heals.' @"
if ($group.bound(skill.getId())) continue;

						// Do not save heals.
"@
Set-BuffRule $player '// Check if the skill is active.' @"
skill = $paired.current(this, skill);
		if (skill != null && !$group.allowed(skill.getId(), this, this))
		{
			sendMessage("Для цього вміння потрібна група.");
			sendPacket(ActionFailed.STATIC_PACKET);
			return false;
		}
		// Check if the skill is active.
"@
Set-BuffRule 'network/serverpackets/ShortcutInit.java' 'player.getAllShortcuts() : Collections.emptyList()' "player.getAllShortcuts().stream().map(sc -> $paired.shortcut(player, sc)).toList() : Collections.emptyList()"
Set-BuffRule 'taskmanagers/AutoUseTaskManager.java' '// Buff use check.' @"
if (pet == null) skill = $paired.current(player, skill);
						if (!$group.allowed(skill.getId(), player, player)) continue BUFFS;
						// Buff use check.
"@

$list = 'entity/actor/holders/creature/EffectList.java'
# Hold the same lock until the slot, actual effects and stats agree. Two
# casters may finish different halves of one pair in the same game tick.
Set-BuffRule $list 'public void add(BuffInfo info)' @"
public void add(BuffInfo info)
	{
		if (info != null && $paired.sharedSlot(info.getSkill()))
		{
			synchronized (this) { addEffects(info); }
		}
		else addEffects(info);
	}

	private void addEffects(BuffInfo info)
"@
Set-BuffRule $list 'return _stackedEffects.get(type);' "return $paired.lookup(_stackedEffects, type);"
Set-BuffRule $list 'if (_stackedEffects.containsKey(skill.getAbnormalType()))' @"
if (!$paired.accept(this, _stackedEffects, info)) return;
				if (_stackedEffects.containsKey(skill.getAbnormalType()))
"@
Set-BuffRule 'entity/actor/stat/CreatureStat.java' 'mpConsume += _creature.getDanceCount() * nextDanceMpCost;' @"
mpConsume = $rhythms.rhythm(skill.getId()) ? $rhythms.price(_creature, mpConsume)
				: mpConsume + _creature.getDanceCount() * nextDanceMpCost;
"@

$party = 'entity/groups/Party.java'
Set-BuffRule $party '_members.add(player);' @"
_members.add(player);
		if (_members.size() == 2) $group.joined(getLeader());
		$group.joined(player);
"@
Set-BuffRule $party '_members.remove(player);' @"
_members.remove(player);
			$group.left(player, this);
"@
# Incoming attacks and DOTs enter here. Returned hits call the 5-argument overload directly.
foreach ($hit in @('reduceCurrentHp(amount, attacker, true, false, skill);', 'reduceCurrentHp(amount, attacker, !skill.isToggle(), true, skill);')) {
    Set-BuffRule 'entity/actor/Creature.java' $hit @"
final double beforeRhythm = $rhythms.beforeDamage(this, attacker);
		$hit
		if (beforeRhythm > 0) $rhythms.reflect(this, attacker, beforeRhythm, amount);
"@
}

# Apply Shadows after movement additions (boots, Wind Walk, Body). Default
# multipliers run at priority 20, before flat bonuses at 30.
Set-BuffRule 'mechanics/stats/functions/FuncTemplate.java' 'return (AbstractFunction) _constructor.newInstance(_stat, _order, owner, _value, _applyCond);' @"
final int order = (_stat == Stat.MOVE_SPEED && skill != null && skill.getId() == $rhythms.SHADOWS) ? 90 : _order;
			return (AbstractFunction) _constructor.newInstance(_stat, order, owner, _value, _applyCond);
"@

# Reject stale targets before Touch of Eva applies its instant heal.
Set-BuffRule 'mechanics/skill/Skill.java' '// Check negative effect skills against target.' @"
if (!$group.allowed(_id, effector, effected)) return;
		// Check negative effect skills against target.
"@
# The stock Aura handler returns every valid creature. Apply the requested
# randomized cap once per full list, including PvP, only to the new attack.
Set-BuffRule 'mechanics/skill/Skill.java' '// Prevent monsters buffing playables.' @"
if (_id == $tanks.CRUSHER && !onlyFirst && result != null)
				{
					int limit = getAffectLimit();
					if (result.size() > limit)
					{
						result.sort(java.util.Comparator.comparingDouble(obj -> creature.calculateDistance3D(obj)));
						return new java.util.ArrayList<>(result.subList(0, limit));
					}
				}
				// Prevent monsters buffing playables.
"@
$mana = 'double damage = (Math.sqrt(mAtk) * skill.getPower(attacker, target, isPvP, isPvE) * (mp / 97)) / mDef;'
Set-BuffRule 'mechanics/stats/Formulas.java' $mana @"
$mana
		damage = $tanks.manaDamage(target, damage);
"@
# Fixed cooldowns are independent of mastery procs, equipment and class multipliers.
Set-BuffRule 'mechanics/stats/Formulas.java' 'if (sk.isStatic())' "if (sk.isStatic() || $tanks.fixed(sk.getId()))"
$reuse = 'reuseDelay = (int) (reuseDelay * ClassBalanceConfig.SKILL_REUSE_MULTIPLIERS[asPlayer().getPlayerClass().getId()]);'
Set-BuffRule 'entity/actor/Creature.java' $reuse "if (!$tanks.fixed(skill.getId())) $reuse"
