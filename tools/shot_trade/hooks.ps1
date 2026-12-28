# H35. RequestBuyItem and MultiSellChoose both validate against the parsed offers.
# Filter only their outputs. Keep recipe ingredients, owned items and private trades.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'

function Set-ShotHook([string]$Name, [string]$Before, [string]$After) {
    $path = Join-Path $GameSources "data/xml/$Name.java"
    $body = [IO.File]::ReadAllText($path)
    $nl = if ($body.Contains("`r`n")) { "`r`n" } else { "`n" }
    $old = $Before.Replace("`r`n", "`n").Replace("`n", $nl)
    $new = $After.Replace("`r`n", "`n").Replace("`n", $nl)
    if ($body.Contains($new)) { return }
    if ($body.Contains('AIBOTS-HOOK H35') -or $body.IndexOf($old) -lt 0 -or $body.IndexOf($old) -ne $body.LastIndexOf($old)) {
        throw "[H35] Incompatible shop loader: $path"
    }
    [IO.File]::WriteAllText($path, $body.Replace($old, $new), [Text.UTF8Encoding]::new($false))
}

Set-ShotHook BuyListData 'itemId = Integer.parseInt(attr.getNodeValue());' @'
itemId = Integer.parseInt(attr.getNodeValue());
							if (org.l2jmobius.gameserver.aibots.AiShotTrade.craftOnly(itemId)) // AIBOTS-HOOK H35a
							{
								continue;
							}
'@

# A mixed bundle is one offer. Never sell just part of it for the original price.
$original = @'
final Entry e = parseEntry(d, entryId++, list);
							list.getEntries().add(e);
'@
Set-ShotHook MultisellData $original @'
final Entry e = parseEntry(d, entryId, list);
							if (e.getProducts().stream().noneMatch(p -> org.l2jmobius.gameserver.aibots.AiShotTrade.craftOnly(p.getItemId()))) // AIBOTS-HOOK H35b
							{
								list.getEntries().add(e);
								entryId++;
							}
'@
