package org.l2jmobius.gameserver.network.clientpackets;

public final class FighterLooksTest
{
    public static void main(String[] args)
    {
        int accepted = 0;
        int blackWomen = 0;
        for (int id : new int[] {0, 10, 18, 25, 31, 38, 44, 49, 53})
        {
            for (boolean female : new boolean[] {false, true})
            {
                for (int style = -1; style <= 7; style++)
                for (int color = -1; color <= 5; color++)
                for (int face = -1; face <= 5; face++)
                {
                    boolean maleFighter = (id == 0) && !female;
                    boolean blackDye = id == 0 || (id == 10 && female);
                    boolean valid = style >= 0 && color >= 0 && face >= 0 &&
                        style < (female ? 7 : (maleFighter ? 6 : 5)) &&
                        color < (blackDye ? 5 : 4) && face < (maleFighter ? 5 : 3);
                    var look = CharacterCreate.creationLook(id, female, style, color, face);
                    if (valid != (look != null) || valid && (look.getHairStyle() != style ||
                        look.getHairColor() != color || look.getFace() != face || look.isFemale() != female))
                    {
                        throw new AssertionError(id + "/" + female + "/" + style + "/" + color + "/" + face);
                    }
                    if (valid) accepted++;
                    if (look != null && female && color == 4) blackWomen++;
                }
            }
        }
        if (blackWomen != 2 * 7 * 3) throw new AssertionError("Expected black on both human classes, seven styles and three faces");
        if (CharacterCreate.creationLook(0, false, 261, 4, 4) != null ||
            CharacterCreate.creationLook(0, true, 0, 260, 0) != null) throw new AssertionError("narrowing");
        System.out.println("Verified all nine base classes and both sexes, " + accepted + " valid combinations");
    }
}
