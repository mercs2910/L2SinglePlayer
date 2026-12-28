# H39. Human fighters and female human mages can use black dye. Extra faces and style stay male fighter-only.
param([Parameter(Mandatory=$true)][string]$GameSources)
$ErrorActionPreference = 'Stop'
$path = Join-Path $GameSources 'network/clientpackets/CharacterCreate.java'
$body = [IO.File]::ReadAllText($path)
$nl = if ($body.Contains("`r`n")) { "`r`n" } else { "`n" }
$body = $body.Replace("`r`n", "`n")
function Replace-Once([string]$old, [string]$new) {
    if (!$script:body.Contains($old) -or $script:body.IndexOf($old) -ne $script:body.LastIndexOf($old)) {
        throw "[H39] Unexpected creation logic in $path ($old)"
    }
    $script:body = $script:body.Replace($old, $new.Replace("`r`n", "`n"))
}
$limits = @'
		final boolean fighter = classId == PlayerClass.FIGHTER.getId();
		final boolean maleFighter = !female && fighter;
		final boolean blackDye = fighter || (female && (classId == PlayerClass.MAGE.getId()));
		final int lastStyle = female ? 6 : (maleFighter ? 5 : 4);
		if ((style < 0) || (style > lastStyle) || (color < 0) || (color > (blackDye ? 4 : 3)) || (face < 0) || (face > (maleFighter ? 4 : 2)))
'@
$limits = $limits.Replace("`r`n", "`n")
if ($body.Contains('AIBOTS-HOOK H39')) {
    if ($body.Contains($limits)) { return }
    # Upgrade a previously patched checkout without rewriting any other creation checks.
    $oldLimits = @'
		final boolean fighter = !female && (classId == PlayerClass.FIGHTER.getId());
		final int lastStyle = female ? 6 : (fighter ? 5 : 4);
		if ((style < 0) || (style > lastStyle) || (color < 0) || (color > (fighter ? 4 : 3)) || (face < 0) || (face > (fighter ? 4 : 2)))
'@
    Replace-Once $oldLimits.Replace("`r`n", "`n") $limits
    [IO.File]::WriteAllText($path, $body.Replace("`n", $nl), [Text.UTF8Encoding]::new($false))
    return
}
# Validate the full packet values before narrowing to the stored byte fields.
foreach ($field in '_hairStyle', '_hairColor', '_face') {
    Replace-Once "private byte $field;" "private int $field;"
    Replace-Once "$field = (byte) readInt();" "$field = readInt();"
}
Replace-Once 'private int _face;' @"
private int _face;

	// AIBOTS-HOOK H39
	static PlayerAppearance creationLook(int classId, boolean female, int style, int color, int face)
	{
$limits
		{
			return null;
		}
		return new PlayerAppearance((byte) face, (byte) color, (byte) style, female);
	}
"@
# Anchor the whole block so later core checks are never silently discarded.
$checks = @'
if ((_face > 2) || (_face < 0))
		{
			PacketLogger.warning("Character Creation Failure: Character face " + _face + " is invalid. Possible client hack. " + client);
			client.sendPacket(new CharCreateFail(CharCreateFail.REASON_CREATION_FAILED));
			return;
		}

		if ((_hairStyle < 0) || (!_isFemale && (_hairStyle > 4)) || (_isFemale && (_hairStyle > 6)))
		{
			PacketLogger.warning("Character Creation Failure: Character hair style " + _hairStyle + " is invalid. Possible client hack. " + client);
			client.sendPacket(new CharCreateFail(CharCreateFail.REASON_CREATION_FAILED));
			return;
		}

		if ((_hairColor > 3) || (_hairColor < 0))
		{
			PacketLogger.warning("Character Creation Failure: Character hair color " + _hairColor + " is invalid. Possible client hack. " + client);
			client.sendPacket(new CharCreateFail(CharCreateFail.REASON_CREATION_FAILED));
			return;
		}
'@
$checks = $checks.Replace("`r`n", "`n")
if (!$body.Contains($checks)) {
    $checks = $checks.Replace("`n`n", "`n`t`t`n")
}
$replacement = @'
final PlayerAppearance appearance = creationLook(_classId, _isFemale, _hairStyle, _hairColor, _face);
		if (appearance == null)
		{
			PacketLogger.warning("Invalid character appearance " + _hairStyle + "/" + _hairColor + "/" + _face + " for class " + _classId + " " + client);
			client.sendPacket(new CharCreateFail(CharCreateFail.REASON_CREATION_FAILED));
			return;
		}
'@
Replace-Once $checks $replacement
Replace-Once 'new PlayerAppearance(_face, _hairColor, _hairStyle, _isFemale)' 'appearance'
[IO.File]::WriteAllText($path, $body.Replace("`n", $nl), [Text.UTF8Encoding]::new($false))
