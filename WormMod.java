import java.lang.reflect.*;

public class WormMod {
    private static final String P = "com.fsilva.marcelo.lostminer.";
    private Boolean had;
    private boolean errorShown;
    private java.util.List<Object> before;
    private Object worm, model;
    private float baseScale, wormX, wormY;
    private long lastTime;

    public void onPlayerTick(Object ignored, float dt) {
        try {
            Object renderer = stat("utils.ClassContainer", "renderer");
            boolean has = eggInHotbar(get(renderer, "gui1"));
            if (had != null && !had && has) spawn(renderer);
            had = has;
            grow(renderer);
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
        int type = snake();
        shrink();
        before = mobs(renderer);
        Method m = renderer.getClass().getDeclaredMethod("summonMob",
                int.class, float.class, float.class, float.class);
        m.setAccessible(true);
        m.invoke(renderer, type, x, y, 3f);
        toast("Worm summoned!");
    }

    private void grow(Object renderer) throws Exception {
        if (before == null && worm == null) return;
        java.util.List<Object> now = mobs(renderer);
        if (before != null) {
            for (Object mob : now) {
                if (!before.contains(mob) && ((Number) get(mob, "tipo")).intValue() == snake()) {
                    worm = mob;
                    model = get(get(mob, "thismob"), "esse");
                    baseScale = 1f;
                    Object pos = get(mob, "posJPCT");
                    wormX = ((Number) get(pos, "x")).floatValue();
                    wormY = ((Number) get(pos, "y")).floatValue();
                    lastTime = System.nanoTime();
                    toast("Worm grows!");
                    before = null;
                    break;
                }
            }
        }
        if (worm == null) return;
        if (!now.contains(worm) || ((Number) get(worm, "tipo")).intValue() != snake()) shrink();
        else {
            scale(baseScale * 3f);
            chase(renderer);
        }
    }

    // Moves the worm straight to the player, ignoring blocks.
    private void chase(Object renderer) throws Exception {
        long time = System.nanoTime();
        float seconds = Math.min((time - lastTime) / 1e9f, 0.1f);
        lastTime = time;
        Object pos = get(get(renderer, "player"), "posJPCT");
        float dx = ((Number) get(pos, "x")).floatValue() - wormX;
        float dy = ((Number) get(pos, "y")).floatValue() - wormY;
        float distance = (float) Math.sqrt(dx * dx + dy * dy);
        if (distance > 8f) {
            float step = Math.min(25f * seconds, distance - 8f);
            wormX += dx / distance * step;
            wormY += dy / distance * step;
        }
        worm.getClass().getMethod("setPosition", float.class, float.class).invoke(worm, wormX, wormY);
        Object body = get(worm, "body");
        if (body != null) {
            body.getClass().getMethod("clearForces").invoke(body);
            body.getClass().getMethod("setLinearVelocity", float.class, float.class).invoke(body, 0f, 0f);
        }
    }

    private void shrink() throws Exception {
        if (worm != null) scale(baseScale);
        worm = null;
        model = null;
    }

    private void scale(float value) throws Exception {
        model.getClass().getMethod("setScale", float.class).invoke(model, value);
    }

    private static int snake() throws Exception {
        return ((Number) stat("globalvalues.MobsValues", "SNAKE3")).intValue();
    }

    private static java.util.List<Object> mobs(Object renderer) throws Exception {
        Object list = get(get(renderer, "mm"), "mobs_visiveis");
        int size = ((Number) get(list, "size")).intValue();
        Object[] array = (Object[]) get(list, "array");
        return new java.util.ArrayList<Object>(java.util.Arrays.asList(array).subList(0, size));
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
