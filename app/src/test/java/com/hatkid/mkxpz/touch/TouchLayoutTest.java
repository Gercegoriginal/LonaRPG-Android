package com.hatkid.mkxpz.touch;

import android.view.KeyEvent;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class TouchLayoutTest {
    @Test public void deletedKeysStayDeleted() throws Exception {
        TouchLayout layout = TouchLayout.genericDefault();
        layout.controls.removeIf(c -> c.key == KeyEvent.KEYCODE_Q || c.key == -101);
        layout.mouseMode = true;
        TouchLayout restored = TouchLayout.fromJson(layout.toJson());
        assertEquals(layout.controls.size(), restored.controls.size());
        assertTrue(restored.mouseMode);
    }

    @Test public void customAltPositionSurvivesReload() throws Exception {
        TouchLayout layout = new TouchLayout();
        layout.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_ALT_LEFT,
                "Alt", 0.24f, 0.85f, 77));
        TouchLayout restored = TouchLayout.fromJson(layout.toJson());
        assertEquals(77, restored.controls.get(0).size, 0.001f);
        assertEquals(0.24f, restored.controls.get(0).x, 0.001f);
    }

    @Test public void legacyLayoutStillGetsNewControls() throws Exception {
        TouchLayout layout = new TouchLayout();
        layout.controls.add(TouchLayout.genericDefault().controls.get(0));
        JSONObject old = layout.toJson().put("version", 1);
        TouchLayout migrated = TouchLayout.fromJson(old);
        assertTrue(migrated.controls.stream().anyMatch(c -> c.key == -101));
        migrated.controls.removeIf(c -> c.key == -101);
        assertEquals(migrated.controls.size(), TouchLayout.fromJson(migrated.toJson()).controls.size());
    }

    @Test public void oneShotRoundTripKeepsItsOwnKeys() throws Exception {
        TouchLayout layout = TouchLayout.oneshotDefault();
        assertEquals(layout.controls.size(), TouchLayout.fromJson(layout.toJson()).controls.size());
    }

    @Test public void oldOneShotLayoutSkipsLonaMigration() throws Exception {
        TouchLayout layout = TouchLayout.oneshotDefault();
        JSONObject old = layout.toJson().put("version", 1);
        assertEquals(layout.controls.size(), TouchLayout.fromJson(old, true).controls.size());
    }
}
