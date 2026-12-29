# H42. Called by setup 09 and by the isolated build. The core still runs without the bot module.
function Set-NavigationCode([string]$File, [string]$Id, [string]$Original, [string]$Replacement) {
    $path = Join-Path $GameSources $File
    $body = [IO.File]::ReadAllText($path)
    $newline = if ($body.Contains("`r`n")) { "`r`n" } else { "`n" }
    $new = $Replacement.Replace("`r`n", "`n").TrimEnd().Replace("`n", $newline)
    if ($body.Contains("AIBOTS-HOOK $Id")) {
        if (!$body.Contains($new)) { throw "[$Id] incompatible callback in $path" }
        return
    }
    $matchesAt = [regex]::Matches($body, $Original)
    if ($matchesAt.Count -ne 1) { throw "[$Id] expected one original in $path" }
    $found = $matchesAt[0]
    [IO.File]::WriteAllText($path, $body.Remove($found.Index, $found.Length).Insert($found.Index, $new), [Text.UTF8Encoding]::new($false))
}

$ai = 'ai/CreatureAI.java'
Add-CombatHook $ai 'H42a' 'public class CreatureAI extends AbstractAI\r?\n\{' @'
	public static volatile java.util.function.BiPredicate<Creature, Integer> AIBOTS_APPROACH; // AIBOTS-HOOK H42a

	public boolean approachMonster(WorldObject target)
	{
		final var approach = AIBOTS_APPROACH;
		if ((approach == null) || !_actor.isPlayer() || (target == null) || !target.isMonster())
		{
			return false;
		}
		if ((_intention == Intention.ATTACK) && (target == getAttackTarget()))
		{
			return approach.test(_actor, _actor.getPhysicalAttackRange());
		}
		return (_intention == Intention.CAST) && (target == getCastTarget()) && (_skill != null) && _skill.hasNegativeEffect()
			&& (_skill.getCastRange() > 0) && approach.test(_actor, _actor.getMagicalAttackRange(_skill));
	}
'@
Add-CombatHook $ai 'H42b' 'protected boolean maybeMoveToPawn\(WorldObject target, int offsetValue\)\r?\n\t\{' @'
		if ((offsetValue >= 0) && approachMonster(target)) // AIBOTS-HOOK H42b
		{
			return true;
		}
'@
Add-CombatHook 'taskmanagers/CreatureFollowTaskManager.java' 'H42c' 'final int followRange = range == -1 \? Rnd.get\(50, 100\) : range;' @'
					if ((range >= 0) && creature.isPlayer() && ai.approachMonster(followTarget)) // AIBOTS-HOOK H42c
					{
						return;
					}
'@

# Only the initial request can walk to a point with sight. Player.doCast still checks the real line of sight.
$playerFile = 'entity/actor/Player.java'
Set-NavigationCode $playerFile 'H42d' 'if \(!checkUseMagicConditions\(skill, forceUse, dontMove\)\)' @'
if (!checkUseMagicConditions(skill, forceUse, dontMove, true)) // AIBOTS-HOOK H42d
'@
Add-CombatHook $playerFile 'H42e' 'private boolean checkUseMagicConditions\(Skill skill, boolean forceUse, boolean dontMove\)' @'
	{
		return checkUseMagicConditions(skill, forceUse, dontMove, false); // AIBOTS-HOOK H42e
	}

	private boolean checkUseMagicConditions(Skill skill, boolean forceUse, boolean dontMove, boolean request)
'@
Add-CombatHook $playerFile 'H42f' 'else if \(!GeoEngine.getInstance\(\).canSeeTarget\(this, target\)\)\r?\n\t{3}\{' @'
				if (request && !dontMove && skill.hasNegativeEffect() && (target != null) && target.isMonster() // AIBOTS-HOOK H42f
					&& target.isAutoAttackable(this) && !isMovementDisabled() && !isFlying() && !isInVehicle() && !isInsideZone(ZoneId.WATER)
					&& (org.l2jmobius.gameserver.ai.CreatureAI.AIBOTS_APPROACH != null))
				{
					return true;
				}
'@

$ap = 'taskmanagers/AutoPlayTaskManager.java'
Add-CombatHook $ap 'H42g' 'public class AutoPlayTaskManager\r?\n\{' @'
	public static volatile java.util.function.BiFunction<Player, java.util.List<Monster>, Monster> AIBOTS_PICK; // AIBOTS-HOOK H42g
	public static volatile java.util.function.BiPredicate<Player, Creature> AIBOTS_ADVANCE;
'@
# Leave the existing target mode, spoil, party assist and respectful-hunting checks in charge.
Set-NavigationCode $ap 'H42h' '\t{5}creature = World\.getNearestVisibleObjectInRange\(player, Creature\.class, player\.getAutoPlaySettings\(\)\.isShortRange\(\) && \(targetMode != 2 /\* Characters \*/\) \? AutoPlayConfig\.AUTO_PLAY_SHORT_RANGE : AutoPlayConfig\.AUTO_PLAY_LONG_RANGE, nearby ->' @'
					final int searchRange = player.getAutoPlaySettings().isShortRange() && (targetMode != 2) ? AutoPlayConfig.AUTO_PLAY_SHORT_RANGE : AutoPlayConfig.AUTO_PLAY_LONG_RANGE; // AIBOTS-HOOK H42h
					final java.util.function.Predicate<Creature> available = nearby ->
'@
Set-NavigationCode $ap 'H42i' '\t{6}// Check if creature is reachable\.\r?\n\t{6}return \(Math.abs\(player.getZ\(\) - nearby.getZ\(\)\) < 800\) && GeoEngine.getInstance\(\).canSeeTarget\(player, nearby\) && GeoEngine.getInstance\(\).canMoveToTarget\(player.getX\(\), player.getY\(\), player.getZ\(\), nearby.getX\(\), nearby.getY\(\), nearby.getZ\(\), player.getInstanceId\(\)\);\r?\n\t{5}\}\);' @'
						return Math.abs(player.getZ() - nearby.getZ()) < 800; // AIBOTS-HOOK H42i
					};
					final var pick = AIBOTS_PICK;
					if ((targetMode == 1) && (pick != null))
					{
						creature = pick.apply(player, World.getVisibleObjectsInRange(player, Monster.class, searchRange, available::test));
					}
					else
					{
						creature = World.getNearestVisibleObjectInRange(player, Creature.class, searchRange, nearby -> available.test(nearby)
							&& GeoEngine.getInstance().canSeeTarget(player, nearby) && GeoEngine.getInstance().canMoveToTarget(player.getX(), player.getY(), player.getZ(), nearby.getX(), nearby.getY(), nearby.getZ(), player.getInstanceId()));
					}
'@
Add-CombatHook $ap 'H42j' 'else if \(\(creature.getTarget\(\) == player\) \|\| \(creature.getTarget\(\) == null\)\)\r?\n\t+\{' @'
						if ((AIBOTS_ADVANCE != null) && AIBOTS_ADVANCE.test(player, creature)) // AIBOTS-HOOK H42j
						{
							IDLE_COUNT.remove(player);
							continue PLAY;
						}
'@
Add-CombatHook $ap 'H42k' 'player.setTarget\(creature\);' @'
					if ((AIBOTS_ADVANCE != null) && AIBOTS_ADVANCE.test(player, creature)) // AIBOTS-HOOK H42k
					{
						continue PLAY;
					}
'@
