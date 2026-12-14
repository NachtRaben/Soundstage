package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.armaweave.browse.Browser;
import dev.armadeus.armaweave.Canvas;
import com.nachtraben.soundstage.client.armaweave.map.NodeMap;

import java.util.Map;

// A page once shown, as its model reaches it: a layer of the game's screen, or a pop-out window's view.
public interface Shown extends Browser.Host {
    // A <canvas is="name"> drawn from its element's values; accent is the page's accent colour where the host knows it.
    @FunctionalInterface
    interface Paint {
        void paint(Canvas c, Map<String, Object> values, float x, float y, float w, float h);
    }

    // The model changed in a way its next publish would not show soon enough.
    void refresh();

    // Shows the model as it now stands, then gives the element with this id the keyboard focus.
    void focus(String id);

    // Shows the model as it now stands, then scrolls the element with this id into view.
    default void reveal(String id) {}

    void paint(String name, Paint paint);

    void map(String name, NodeMap map);

    // A menu at the pointer over this page; the model's closer closes it.
    void menu(String page, PageMenus.Menu model);
}
