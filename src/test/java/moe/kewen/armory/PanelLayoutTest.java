package moe.kewen.armory;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PanelLayoutTest {
    @Test void translatedNamesMatchTheActualSavedAttachmentIds() {
        var keys=moe.kewen.protocol.Wire.SLOTS;
        assertEquals("握把",PanelLayout.partName(keys.indexOf("GRIP")));
        assertEquals("枪托",PanelLayout.partName(keys.indexOf("STOCK")));
        assertEquals("激光",PanelLayout.partName(keys.indexOf("LASER")));
        assertEquals("瞄具",PanelLayout.partName(keys.indexOf("SCOPE")));
        assertEquals("枪口",PanelLayout.partName(keys.indexOf("MUZZLE")));
    }
    @Test void noOverlapsFromMinimumGuiToWideScreens() {
        for (int width: new int[]{320,360,427,480,640,960,1440,2048}) for (int height=240;height<=560;height++) {
            var a=PanelLayout.of(width,height);
            assertTrue(a.x()>=6 && a.y()>=6);
            assertTrue(a.searchW()>=98 && a.rows()>=5);
            assertTrue(a.partY(4)+a.partH()<=a.foot());
            assertTrue(a.gunY(3)<a.partY(0));
            assertTrue(a.rowY(a.rows())<=a.nav());
            assertTrue(a.nav()+15<a.foot());
            assertTrue(a.cancelX()+44<a.saveX());
            assertTrue(a.browserX()>a.x()+a.left());
        }
    }
}
