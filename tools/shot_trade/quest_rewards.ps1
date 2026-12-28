# Preserve each original roll, profession and item rate. giveAdena(false)
# sends the usual quest notification without a second adena multiplier.
param([Parameter(Mandatory=$true)][string]$DataRoot)
$ErrorActionPreference = 'Stop'

$QuestRoot = Join-Path $DataRoot 'scripts/quests'
$pending = @{}

# Check every anchor (including the already patched form) before changing any file.
function Set-Reward([string]$source, [string]$before, [string]$after) {
    $body = if ($pending.ContainsKey($source)) { $pending[$source] } else { [IO.File]::ReadAllText($source) }
    $nl = if ($body.Contains("`r`n")) { "`r`n" } else { "`n" }
    $after = $after.Replace("`r`n", "`n").Replace("`n", $nl)
    $found = [regex]::Matches($body, [regex]::Escape($before)).Count
    $done = [regex]::Matches($body, [regex]::Escape($after)).Count
    if ($found + $done -ne 1) { throw "Expected one reward in $source for: $before" }
    if ($found) { $pending[$source] = $body.Replace($before, $after) }
}

# The dwarf may still choose materials or adena. 10 x 650 + 40 x 250 = 1,650 x 10.
$winter = Join-Path $QuestRoot 'Q00116_BeyondTheHillsOfWinter'
$script = Join-Path $winter 'Q00116_BeyondTheHillsOfWinter.java'
Set-Reward $script 'private static final int SSD = 1463;' @'
private static final int CRYSTAL_D = 1458;
	private static final int SOUL_ORE = 1785;
'@
Set-Reward $script 'rewardItems(player, SSD, 1650);' @'
rewardItems(player, CRYSTAL_D, 10);
				rewardItems(player, SOUL_ORE, 40);
'@
Set-Reward (Join-Path $winter '32052-01.htm') "I'll take the materials." "I'll take the D-grade crystals and Soul Ore."

$nestle = Join-Path $QuestRoot 'Q00327_RecoverTheFarmland'
Set-Reward (Join-Path $nestle '30314-01.htm') 'I will give you several useful items.' 'I can offer useful items or adena, depending on the relic.'
Set-Reward (Join-Path $nestle '30314-01.htm') 'I will trade relics for items.' 'I will trade my relics.'
Set-Reward (Join-Path $nestle '30314-03.htm') 'Take these! I have packed several items that will be useful to a mercenary!' 'Here is your adena for the urn!'
Set-Reward (Join-Path $nestle '30314-06.htm') 'Here are some items you will find useful.' 'Here is your adena for the necklace.'

# Spiked Stakato Drone (22116). Retain both independent spoil rolls.
$npc = Join-Path $DataRoot 'stats/npcs/22100-22199.xml'
Set-Reward $npc '<item id="5145" min="1" max="1" chance="0.5" /> <!-- Compressed Package of Spiritshots: S-grade -->' '<item id="1462" min="2" max="2" chance="0.5" /> <!-- Crystal: S Grade -->'
Set-Reward $npc '<item id="5151" min="1" max="1" chance="0.5" /> <!-- Compressed Package of Blessed Spiritshots: S-grade -->' '<item id="3031" min="289" max="289" chance="0.5" /> <!-- Spirit Ore -->'

$rules = @{
    Q00327_RecoverTheFarmland = @(
        'rewardItems(player, SOULSHOT_D, 70 + getRandom(41));',
        'rewardItems(player, SPIRITSHOT_D, 50 + getRandom(41));'
    )
    Q00333_HuntOfTheBlackLion = @(
        'giveItems(player, player.isMageClass() ? SPIRITSHOT_D : SOULSHOT_D, player.isMageClass() ? 50 : 100);',
        'giveItems(player, player.isMageClass() ? SPIRITSHOT_D : SOULSHOT_D, player.isMageClass() ? 100 : 200);',
        'giveItems(player, player.isMageClass() ? SPIRITSHOT_D : SOULSHOT_D, player.isMageClass() ? 200 : 400);'
    )
    Q00343_UnderTheShadowOfTheIvoryTower = @(
        'giveItems(player, 2511, (getRandom(200) + 401));',
        'giveItems(player, 2510, (getRandom(200) + 401));'
    )
}
foreach ($name in $rules.Keys) {
    $path = Join-Path $QuestRoot "$name/$name.java"
    foreach ($line in $rules[$name]) {
        $rated = if ($line.StartsWith('rewardItems(')) { 'true' } else { 'false' }
        $argsText = $line -replace '^\w+\(player, ', '' -replace '\);$', ''
        $replacement = "giveAdena(player, org.l2jmobius.gameserver.aibots.AiShotTrade.rewardAdena($argsText, $rated), false);"
        Set-Reward $path $line $replacement
    }
}
foreach ($path in $pending.Keys) {
    [IO.File]::WriteAllText($path, $pending[$path], [Text.UTF8Encoding]::new($false))
}
