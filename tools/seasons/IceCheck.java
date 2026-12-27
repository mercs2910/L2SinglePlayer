import java.nio.*;
import java.nio.file.*;
import org.l2jmobius.gameserver.geoengine.geodata.regions.Region;

// Use the installed game server's actual reader, including multilayer selection.
class IceCheck {
    static Region load(String dir) throws Exception {
        return new Region(ByteBuffer.wrap(Files.readAllBytes(Path.of("server/game/data").resolve(dir).resolve("23_24.l2j"))).order(ByteOrder.LITTLE_ENDIAN));
    }
    public static void main(String[] args) throws Exception {
        Region sea=load("geodata"), winter=load(args.length==0?"icegeo":args[0]);
        int preserved=0, bridges=0, changed=0;
        for(int x=0;x<2048;x++)for(int y=0;y<2048;y++) {
            int old=sea.getNearestZ(x,y,-3776);
            if(winter.getNearestZ(x,y,old)!=old)throw new AssertionError("lost ground");
            preserved++;
            if(old!=-3776 && winter.getNearestZ(x,y,-3776)==-3776){
                changed++;
                if(!winter.checkNearestNswe(x,y,-3776,15))throw new AssertionError("blocked");
                int bridge=sea.getNearestZ(x,y,-3500);
                if(bridge>-3672 && winter.getNearestZ(x,y,bridge)==bridge) bridges++;
            }
        }
        for(int y=224264;y<=224904;y+=16){
            int floor=sea.getNearestZ(109416/16,y/16,-3776);
            int ice=winter.getNearestZ(109416/16,y/16,-3776);
            if(y==224264 || y==224904)System.out.printf("109416 %d: floor %d, frozen %d%n",y,floor,ice);
            if(floor>=-3776 || ice!=-3776)throw new AssertionError("cannot cross");
        }
        if(changed==0 || bridges==0)throw new AssertionError("missing ice/bridges");
        System.out.printf("Heine: preserved %d, new ice %d, upper levels %d%n",preserved,changed,bridges);
    }
}
