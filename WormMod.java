import java.lang.reflect.*;

public class WormMod {
    private static final String P = "com.fsilva.marcelo.lostminer.";
    private Boolean had;
    private boolean errorShown;
    private java.util.List<Object> before;
    private Object worm, model;
    private float baseScale, wormX, wormY;
    private long lastTime;
    private Object world;
    private final Object[][] parts = new Object[PARTS][2]; // [part][facing left / right]
    private final java.util.LinkedList<float[]> trail = new java.util.LinkedList<float[]>();
    private static final int PARTS = 7; // head, 5 body pieces, tail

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
                    trail.clear();
                    before = null;
                    break;
                }
            }
        }
        if (worm == null) return;
        if (!now.contains(worm) || ((Number) get(worm, "tipo")).intValue() != snake()) shrink();
        else {
            scale(0.001f); // hide the snake, the worm is drawn instead
            chase(renderer);
            draw(renderer);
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
            // Up and sideways only near blocks; in open air the worm falls.
            if (ground(renderer, wormX, wormY) || ground(renderer, wormX, wormY + 10f))
                wormY += dy / distance * step;
        }
        if (!ground(renderer, wormX, wormY) && !ground(renderer, wormX, wormY + 10f))
            wormY += 40f * seconds;
        buried(true);
        worm.getClass().getMethod("setPosition", float.class, float.class).invoke(worm, wormX, wormY);
        Object body = get(worm, "body");
        if (body != null) {
            body.getClass().getMethod("clearForces").invoke(body);
            body.getClass().getMethod("setLinearVelocity", float.class, float.class).invoke(body, 0f, 0f);
        }
    }

    private void shrink() throws Exception {
        if (worm != null) {
            scale(baseScale);
            buried(false);
            removeParts();
        }
        worm = null;
        model = null;
    }

    private void draw(Object renderer) throws Exception {
        if (world == null) createParts(renderer);
        Object base = get(model, "obj_base");
        Object center = base.getClass().getMethod("getTransformedCenter").invoke(base);
        float z = ((Number) get(center, "z")).floatValue() - 1f;
        if (trail.isEmpty() || distance(trail.getFirst(), wormX, wormY) >= 1f)
            trail.addFirst(new float[] {wormX, wormY});
        while (trail.size() > 100) trail.removeLast();
        Object player = get(get(renderer, "player"), "posJPCT");
        int side = ((Number) get(player, "x")).floatValue() > wormX ? 1 : 0;
        for (int k = 0; k < PARTS; k++) {
            float[] p = behind(k * 10f, side);
            for (int f = 0; f < 2; f++) {
                Object o = parts[k][f];
                o.getClass().getMethod("setVisibility", boolean.class).invoke(o, f == side);
                o.getClass().getMethod("clearTranslation").invoke(o);
                o.getClass().getMethod("translate", float.class, float.class, float.class)
                        .invoke(o, p[0], p[1] - (k == 0 ? 5f : 0f), z + k * 0.2f);
            }
        }
    }

    // Point on the head's path that lies "length" units behind it.
    private float[] behind(float length, int side) {
        float x = wormX, y = wormY, left = length;
        for (float[] p : trail) {
            float d = distance(p, x, y);
            if (d >= left && d > 0f)
                return new float[] {x + (p[0] - x) * left / d, y + (p[1] - y) * left / d};
            left -= d;
            x = p[0];
            y = p[1];
        }
        return new float[] {x + (side == 1 ? -left : left), y};
    }

    private static float distance(float[] p, float x, float y) {
        return (float) Math.hypot(p[0] - x, p[1] - y);
    }

    private void createParts(Object renderer) throws Exception {
        texture("wormHead", HEAD);
        texture("wormBody", BODY);
        texture("wormTail", TAIL);
        world = get(renderer, "world");
        for (int k = 0; k < PARTS; k++) {
            String name = k == 0 ? "wormHead" : k == PARTS - 1 ? "wormTail" : "wormBody";
            float size = k == 0 ? 34f : 24f;
            for (int f = 0; f < 2; f++) {
                parts[k][f] = quad(name, size, f == 1);
                world.getClass().getMethod("addObject", parts[k][f].getClass()).invoke(world, parts[k][f]);
            }
        }
    }

    private void removeParts() throws Exception {
        if (world == null) return;
        for (Object[] pair : parts)
            for (Object o : pair)
                if (o != null) world.getClass().getMethod("removeObject", o.getClass()).invoke(world, o);
        world = null;
    }

    private static void texture(String name, String data) throws Exception {
        Class<?> manager = Class.forName("com.threed.jpct.TextureManager");
        Object textures = manager.getMethod("getInstance").invoke(null);
        if ((Boolean) manager.getMethod("containsTexture", String.class).invoke(textures, name)) return;
        byte[] png = (byte[]) Class.forName("android.util.Base64")
                .getMethod("decode", String.class, int.class).invoke(null, data, 0);
        Class<?> bitmapClass = Class.forName("android.graphics.Bitmap");
        Object bitmap = Class.forName("android.graphics.BitmapFactory")
                .getMethod("decodeByteArray", byte[].class, int.class, int.class)
                .invoke(null, png, 0, png.length);
        Class<?> textureClass = Class.forName("com.threed.jpct.Texture");
        Object texture = textureClass.getConstructor(bitmapClass, boolean.class).newInstance(bitmap, true);
        manager.getMethod("addTexture", String.class, textureClass).invoke(textures, name, texture);
    }

    private static Object quad(String texture, float size, boolean mirrored) throws Exception {
        Class<?> object = Class.forName("com.threed.jpct.Object3D");
        Class<?> vector = Class.forName("com.threed.jpct.SimpleVector");
        Constructor<?> point = vector.getConstructor(float.class, float.class, float.class);
        float h = size / 2f;
        Object a = point.newInstance(-h, -h, 0f), b = point.newInstance(h, -h, 0f);
        Object c = point.newInstance(-h, h, 0f), d = point.newInstance(h, h, 0f);
        float l = mirrored ? 1f : 0f, r = 1f - l;
        Object o = object.getConstructor(int.class).newInstance(2);
        Method add = object.getMethod("addTriangle", vector, float.class, float.class,
                vector, float.class, float.class, vector, float.class, float.class);
        add.invoke(o, a, l, 0f, c, l, 1f, b, r, 0f);
        add.invoke(o, b, r, 0f, c, l, 1f, d, r, 1f);
        object.getMethod("setTexture", String.class).invoke(o, texture);
        object.getMethod("setCulling", boolean.class).invoke(o, false);
        object.getMethod("setTransparency", int.class).invoke(o, 100);
        object.getMethod("setLighting", int.class).invoke(o, 1); // no lights, full colour
        object.getMethod("setAdditionalColor", int.class, int.class, int.class).invoke(o, 255, 255, 255);
        object.getMethod("build").invoke(o);
        return o;
    }

    // The game removes a mob stuck inside blocks unless it is marked as carried.
    private void buried(boolean safe) throws Exception {
        Field f = worm.getClass().getDeclaredField("sendoCarregado");
        f.setAccessible(true);
        f.setBoolean(worm, safe);
    }

    private static boolean ground(Object renderer, float x, float y) throws Exception {
        int i = (int) Math.floor((y + 5f) / 10f);
        int j = (int) Math.floor((x + 5f) / 10f);
        Method m = Class.forName(P + "chunk.AllChunks")
                .getDeclaredMethod("getBlockTipo", int.class, int.class, int.class);
        m.setAccessible(true);
        int empty = ((Number) get(get(renderer, "mm"), "VAZIO")).intValue();
        try {
            return ((Number) m.invoke(null, i, j, 1)).intValue() != empty;
        } catch (InvocationTargetException outsideWorld) {
            return false;
        }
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

    private static final String HEAD =
        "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";

    private static final String BODY =
        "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";

    private static final String TAIL =
        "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";
}
