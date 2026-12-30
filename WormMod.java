import java.lang.reflect.*;

public class WormMod {
    private static final String P = "com.fsilva.marcelo.lostminer.";
    private Boolean had;
    private boolean errorShown;

    public void onPlayerTick(Object ignored, float dt) {
        try {
            Object renderer = stat("utils.ClassContainer", "renderer");
            boolean has = eggInHotbar(get(renderer, "gui1"));
            if (had != null && !had && has) spawn(renderer);
            had = has;
        } catch (Throwable e) {
            if (!errorShown) toast("Worm error: " + e);
            errorShown = true;
        }
    }

    private boolean eggInHotbar(Object gui) throws Exception {
        int egg = -1;
        for (Object thing : ((java.util.Map<?, ?>) stat("mods.ModLoader", "byKey")).values()) {
            if (String.valueOf(get(thing, "key")).endsWith("worm_egg"))
                egg = ((Number) get(thing, "id")).intValue();
        }
        boolean[] has = (boolean[]) get(gui, "has_item_box");
        boolean[] block = (boolean[]) get(gui, "is_block_box");
        int[] item = (int[]) get(gui, "item_box");
        for (int i = 0; i < has.length; i++)
            if (has[i] && !block[i] && item[i] == egg) return true;
        return false;
    }

    private void spawn(Object renderer) throws Exception {
        Object pos = get(get(renderer, "player"), "posJPCT");
        float x = ((Number) get(pos, "x")).floatValue();
        float y = ((Number) get(pos, "y")).floatValue();
        int type = ((Number) stat("globalvalues.MobsValues", "SNAKE3")).intValue();
        Method m = renderer.getClass().getDeclaredMethod("summonMob",
                int.class, float.class, float.class, float.class);
        m.setAccessible(true);
        m.invoke(renderer, type, x, y, 3f);
        toast("Worm summoned!");
    }

    private static Object stat(String cls, String name) throws Exception {
        Field f = Class.forName(P + cls).getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static Object get(Object o, String name) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException e) {
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void toast(final String text) {
        try {
            final Object app = stat("utils.ClassContainer", "main");
            Runnable show = new Runnable() {
                public void run() {
                    try {
                        Object t = Class.forName("android.widget.Toast")
                                .getMethod("makeText", Class.forName("android.content.Context"),
                                        CharSequence.class, int.class)
                                .invoke(null, app, text, 1);
                        t.getClass().getMethod("show").invoke(t);
                    } catch (Throwable ignored) {
                    }
                }
            };
            app.getClass().getMethod("runOnUiThread", Runnable.class).invoke(app, show);
        } catch (Throwable ignored) {
        }
    }
}
