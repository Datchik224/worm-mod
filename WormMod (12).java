import java.lang.reflect.*;
import java.util.*;

public class WormMod {
    private static final String P = "com.fsilva.marcelo.lostminer.";
    private static final int PARTS = 7; // head, 5 body pieces, tail
    private final List<Worm> worms = new ArrayList<Worm>();
    // Written into the mob; the game saves this number together with the mob.
    private static final int MARK = 777001;
    // Snake pictures we made tiny. The game reuses them, so each one must be restored.
    private final Set<Object> shrunk = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    private Boolean had;
    private boolean errorShown, attacking;
    private List<Object> before;
    private long lastTime;

    private static class Worm {
        Object mob, world, model;
        float x, y;
        long lastBite;
        final Object[][] parts = new Object[PARTS][2];
        final LinkedList<float[]> trail = new LinkedList<float[]>();
    }

    public void onPlayerTick(Object ignored, float dt) {
        try {
            Object renderer = stat("utils.ClassContainer", "renderer");
            acid(renderer);
            tick(renderer);
            room(renderer);
        } catch (Throwable e) {
            if (!errorShown) System.out.println("Worm error: " + e);
            errorShown = true;
        }
    }

    private long lastFlow;

    // Acid flows like a liquid: a source block, a falling stream and up to three
    // side steps. It kills on touch and eats down through everything except flesh.
    private void acid(Object renderer) throws Exception {
        String[] keys = {"acid", "acid1", "acid2", "acid3", "acid_fall"};
        int[] ids = {-1, -1, -1, -1, -1};
        Set<Integer> flesh = new HashSet<Integer>();
        for (Object thing : ((Map<?, ?>) stat("mods.ModLoader", "byKey")).values()) {
            String key = String.valueOf(get(thing, "key"));
            int id = ((Number) get(thing, "id")).intValue();
            for (int k = 0; k < keys.length; k++)
                if (key.equals(keys[k])) ids[k] = id;
            if (key.equals("flesh") || key.equals("exit_flesh")) flesh.add(id);
        }
        if (ids[0] == -1) return;
        Method look = Class.forName(P + "chunk.AllChunks")
                .getDeclaredMethod("getBlockTipo", int.class, int.class, int.class);
        look.setAccessible(true);
        int empty = ((Number) get(get(renderer, "mm"), "VAZIO")).intValue();

        Object player = get(renderer, "player");
        float px = x(player), py = y(player);
        int pi = (int) Math.floor((py + 5f) / 10f);
        int pj = (int) Math.floor((px + 5f) / 10f);
        boolean touched = level(ids, block(look, pi, pj, empty)) >= 0
                || level(ids, block(look, pi + 1, pj, empty)) >= 0;
        for (int side = -1; side <= 1; side += 2)
            if (level(ids, block(look, pi, pj + side, empty)) >= 0
                    && Math.abs(px - (pj + side) * 10f) < 7.8f)
                touched = true;
        if (touched && !(Boolean) get(player, "morreu")) {
            Method die = player.getClass().getDeclaredMethod("morre", boolean.class);
            die.setAccessible(true);
            die.invoke(player, false);
        }

        // Every mob in the acid dies too, the giant worm included.
        for (Object mob : mobs(renderer)) {
            if (isDead(mob)) continue;
            float mx = x(mob), my = y(mob);
            int mi = (int) Math.floor((my + 5f) / 10f);
            int mj = (int) Math.floor((mx + 5f) / 10f);
            boolean inAcid = level(ids, block(look, mi, mj, empty)) >= 0
                    || level(ids, block(look, mi + 1, mj, empty)) >= 0;
            for (int side = -1; side <= 1; side += 2)
                if (level(ids, block(look, mi, mj + side, empty)) >= 0
                        && Math.abs(mx - (mj + side) * 10f) < 7.8f)
                    inAcid = true;
            if (inAcid) damage(mob, 100000);
        }

        long now = System.nanoTime();
        if (now - lastFlow < 400000000L) return;
        lastFlow = now;

        // Look at the whole area first, then change it: one step of flow per turn.
        int unknown = Integer.MIN_VALUE;
        int[][] cells = new int[53][53];
        for (int a = 0; a < 53; a++)
            for (int b = 0; b < 53; b++)
                cells[a][b] = block(look, pi - 26 + a, pj - 26 + b, unknown);
        Object chunks = get(renderer, "cv");
        Method add = chunks.getClass().getMethod("addBloco", int.class, int.class, int.class);
        Method destroy = chunks.getClass().getMethod("destroiBloco",
                int.class, int.class, int.class, boolean.class, boolean.class);
        for (int a = 1; a < 52; a++)
            for (int b = 1; b < 52; b++) {
                int here = level(ids, cells[a][b]);
                if (here < 0) continue;
                int i = pi - 26 + a, j = pj - 26 + b;

                // A flowing block dries up when nothing feeds it any more.
                if (here > 0) {
                    boolean fed = cells[a - 1][b] == unknown || level(ids, cells[a - 1][b]) >= 0;
                    if (cells[a][b] != ids[4])
                        for (int side = -1; side <= 1; side += 2) {
                            int n = level(ids, cells[a][b + side]);
                            if (cells[a][b + side] == unknown
                                    || (n >= 0 && n < here && flesh.contains(cells[a + 1][b + side])))
                                fed = true;
                        }
                    if (!fed) {
                        destroy.invoke(chunks, i, j, 1, false, false);
                        continue;
                    }
                }

                int below = cells[a + 1][b];
                if (below == unknown || level(ids, below) >= 0) continue;
                if (below == empty) {
                    add.invoke(chunks, i + 1, j, ids[4]);
                } else if (!flesh.contains(below)) {
                    destroy.invoke(chunks, i + 1, j, 1, false, false);
                } else {
                    // Standing on flesh: spread to the sides.
                    int next = cells[a][b] == ids[4] ? 1 : here + 1;
                    if (next > 3) continue;
                    for (int side = -1; side <= 1; side += 2)
                        if (cells[a][b + side] == empty && ids[next] != -1)
                            add.invoke(chunks, i, j + side, ids[next]);
                }
            }
    }

    // -1: not acid, 0: source, 1-3: side flow, 1: falling stream.
    private static int level(int[] ids, int block) {
        for (int k = 0; k < ids.length; k++)
            if (ids[k] != -1 && ids[k] == block) return k == 4 ? 1 : k;
        return -1;
    }

    // Block in a cell, or "outside" when the cell is not part of the world.
    private static int block(Method look, int i, int j, int outside) throws Exception {
        try {
            return ((Number) look.invoke(null, i, j, 1)).intValue();
        } catch (InvocationTargetException e) {
            return outside;
        }
    }

    private boolean swallowed, roomLoaded;
    private float[] home;      // where the player was before the worm swallowed them
    private int roomI = 3, roomJ;
    private long buildStarted;  // 0 when no room is being built
    private long lastBuild;
    private int failed;          // temporary check
    private String failInfo = "";
    private boolean[][] placed;  // which cells of the plan are already there

    // The stomach room. F flesh, E exit, A acid, space is empty. The player starts at column 1.
    private static final String[] ROOM = {
        "FFFFFFFFFFFFFFFFFFF",
        "F                 F",
        "F                 F",
        "F                EF",
        "FF               FF",
        " FAAAAAAAAAAAAAAAF ",
        " FAAAAAAAAAAAAAAAF ",
        " FFFFFFFFFFFFFFFFF ",
    };

    private void room(Object renderer) throws Exception {
        Object player = get(renderer, "player");
        if (!roomLoaded) {
            roomLoaded = true;
            java.io.File file = homeFile();
            if (file.exists()) {
                Scanner in = new Scanner(file);
                home = new float[] {Float.parseFloat(in.next()), Float.parseFloat(in.next())};
                roomJ = Integer.parseInt(in.next());
                in.close();
                // An old note from a failed try must not drag the player into the room.
                int ri = (int) Math.floor((y(player) + 5f) / 10f) - roomI;
                int rj = (int) Math.floor((x(player) + 5f) / 10f) - roomJ;
                if (ri < 0 || ri > 7 || rj < 0 || rj > 18) {
                    forget();
                } else {
                    placed = new boolean[ROOM.length + 2 * DEEP][ROOM[0].length() + 2 * SIDE];
                    buildStarted = System.nanoTime();
                }
            }
        }
        if ((Boolean) get(player, "morreu")) {
            swallowed = false;
            buildStarted = 0;
            if (home != null) clearRoom(renderer);
            forget();
            return;
        }
        Method look = Class.forName(P + "chunk.AllChunks")
                .getDeclaredMethod("getBlockTipo", int.class, int.class, int.class);
        look.setAccessible(true);
        int empty = ((Number) get(get(renderer, "mm"), "VAZIO")).intValue();

        if (swallowed) {
            swallowed = false;
            forget(); // a bite means the player is not in the room any more
            if (home == null) {
                // Far away from everything: high in the sky at the edge of the map.
                // The last columns of the world, past the sea.
                int last = ((Number) stat("chunk.AllChunks", "JMAX")).intValue();
                roomJ = last - ROOM[0].length() - SIDE - 2;
                home = new float[] {x(player), y(player)};
                java.io.PrintWriter out = new java.io.PrintWriter(homeFile());
                out.println(home[0] + " " + home[1] + " " + roomJ);
                out.close();
                teleport(renderer, player, (roomJ + 1) * 10f, (roomI + 3) * 10f);
                buildStarted = System.nanoTime();
                placed = new boolean[ROOM.length + 2 * DEEP][ROOM[0].length() + 2 * SIDE];
            }
            return;
        }

        if (home == null) return;
        if (buildStarted != 0) {
            // Stand in the middle first, so the world loads on both sides.
            float sx = (roomJ + 9) * 10f, sy = (roomI + 3) * 10f;
            call(player, "setPos", new Class<?>[] {float.class, float.class}, sx, sy);
            call(get(player, "body"), "setLinearVelocity", new Class<?>[] {float.class, float.class}, 0f, 0f);
            long waited = System.nanoTime() - buildStarted;
            if (waited < 2000000000L) return; // let the game load this place first
            makeSky();
            boolean done = build(look, empty);
            // Never hold the player for long: what is missing gets built later.
            if (done || waited > 7000000000L) {
                buildStarted = 0;
                if (failed > 0) report(renderer, player); // temporary check
                if (placed[DEEP + 4][SIDE + 1]) {
                    teleport(renderer, player, (roomJ + 1) * 10f, (roomI + 3) * 10f);
                } else {
                    clearRoom(renderer);
                    teleport(renderer, player, home[0], home[1]);
                    forget();
                }
            }
            return;
        }
        if (placed != null && Math.abs((int) Math.floor((x(player) + 5f) / 10f) - roomJ - 9) < 30
                && System.nanoTime() - lastBuild > 500000000L) {
            lastBuild = System.nanoTime();
            makeSky();
            build(look, empty);
        }

        // Like another dimension: digging or flying out of the room does not work.
        int row = (int) Math.floor((y(player) + 5f) / 10f) - roomI;
        int col = (int) Math.floor((x(player) + 5f) / 10f) - roomJ;
        if (row < 0 || row > 7 || col < 0 || col > 18) {
            call(player, "startProtecao", new Class<?>[] {});
            teleport(renderer, player, (roomJ + 1) * 10f, (roomI + 3) * 10f);
            return;
        }

        // Touching the exit block brings the player back.
        int exit = blockId("exit_flesh");
        float px = x(player);
        int i = (int) Math.floor((y(player) + 5f) / 10f);
        int j = (int) Math.floor((px + 5f) / 10f);
        boolean touch = block(look, i, j, empty) == exit || block(look, i + 1, j, empty) == exit;
        for (int side = -1; side <= 1; side += 2)
            if (block(look, i, j + side, empty) == exit && Math.abs(px - (j + side) * 10f) < 8.5f)
                touch = true;
        if (touch && Math.abs(j - roomJ - 9) < 12) {
            clearRoom(renderer);
            teleport(renderer, player, home[0], home[1]);
            forget();
        }
    }

    // Empty sky has no piece of the world in memory, so blocks cannot be put there.
    private void makeSky() throws Exception {
        int size = ((Number) stat("chunk.AllChunks", "LARGURA")).intValue();
        Object[] world = (Object[]) stat("chunk.AllChunks", "todoschunks");
        Method create = Class.forName(P + "chunk.MatrixChunkFuncs")
                .getDeclaredMethod("criaMatrixChunk", int.class, int.class);
        create.setAccessible(true);
        boolean created = false;
        for (int i = roomI - DEEP; i < roomI + ROOM.length + DEEP; i++)
            for (int j = roomJ - SIDE; j < roomJ + ROOM[0].length() + SIDE; j++) {
                Object[] line = (Object[]) world[i / size];
                if (line[j / size] == null) {
                    line[j / size] = create.invoke(null, i / size, j / size);
                    created = true;
                }
            }
        // A new piece is empty: everything has to be placed again.
        if (created && placed != null)
            for (boolean[] row : placed) Arrays.fill(row, false);
    }

    // Removes the whole room, both layers.
    private void clearRoom(Object renderer) throws Exception {
        int empty = ((Number) get(get(renderer, "mm"), "VAZIO")).intValue();
        Method change = Class.forName(P + "chunk.AllChunks").getDeclaredMethod("mudaBloco",
                int.class, int.class, int.class, int.class, boolean.class, boolean.class);
        change.setAccessible(true);
        for (int i = roomI - DEEP; i < roomI + ROOM.length + DEEP; i++)
            for (int j = roomJ - SIDE; j < roomJ + ROOM[0].length() + SIDE; j++) {
                change.invoke(null, i, j, 1, empty, false, false);
                change.invoke(null, i, j, 0, empty, false, false);
            }
        placed = null;
    }

    // Temporary: shows where the room went and how much of it was placed.
    private void report(Object renderer, Object player) throws Exception {
        int count = 0;
        for (boolean[] row : placed)
            for (boolean cell : row)
                if (cell) count++;
        toast("room " + roomJ + " / world " + stat("chunk.AllChunks", "JMAX")
                + ", player " + (int) (x(player) / 10f) + " " + (int) (y(player) / 10f)
                + ", blocks " + count + "/" + placed.length * placed[0].length
                + ", failed " + failed + " " + failInfo);
    }

    private static final int SIDE = 6, DEEP = 2; // thickness of flesh around the room

    // Places each block once, so blocks the player later builds or breaks are left
    // alone. Everything around the room of the plan is solid flesh. True when complete.
    private boolean build(Method look, int empty) throws Exception {
        Method change = Class.forName(P + "chunk.AllChunks").getDeclaredMethod("mudaBloco",
                int.class, int.class, int.class, int.class, boolean.class, boolean.class);
        change.setAccessible(true);
        int flesh = blockId("flesh"), exit = blockId("exit_flesh"), acid = blockId("acid");
        boolean done = true;
        int budget = 250; // placed blocks per call, so the game does not freeze
        failed = 0;
        for (int r = placed.length - 1; r >= 0; r--)
            for (int c = 0; c < placed[0].length; c++) {
                if (placed[r][c]) continue;
                if (budget == 0) return false;
                int row = r - DEEP, col = c - SIDE;
                char cell = row >= 0 && row < ROOM.length && col >= 0 && col < ROOM[row].length()
                        ? ROOM[row].charAt(col) : 'F';
                // The corners below the upper part of the room are outside it.
                if (cell == ' ' && (row >= 5 || row == 0)) cell = 'F';
                int i = roomI + row, j = roomJ + col;
                int front = cell == 'F' ? flesh : cell == 'E' ? exit : cell == 'A' ? acid : empty;
                int now = block(look, i, j, Integer.MIN_VALUE);
                // Acid waits for the floor under it, or it would pour away.
                if (now == Integer.MIN_VALUE || (cell == 'A' && !placed[r + 1][c])) {
                    done = false;
                    continue;
                }
                boolean inside = row >= 1 && row <= 6 && col >= 1 && col <= 17;
                if (inside) change.invoke(null, i, j, 0, flesh, false, false);
                // Something else is there (water, ground): clear the cell first.
                if (now != front && now != empty) change.invoke(null, i, j, 1, empty, false, false);
                if (now != front) change.invoke(null, i, j, 1, front, false, false);
                int after = block(look, i, j, Integer.MIN_VALUE);
                if (after == front) {
                    placed[r][c] = true;
                    budget--;
                } else {
                    done = false;
                    failed++; // a failed cell must not use up the budget of the others
                    failInfo = "row " + i + " had " + now + " now " + after + " want " + front;
                }
            }
        return done;
    }

    private static void teleport(Object renderer, Object player, float x, float y) throws Exception {
        Class<?> vector = Class.forName("com.threed.jpct.SimpleVector");
        float z = ((Number) get(get(player, "posJPCT"), "z")).floatValue();
        Object to = vector.getConstructor(float.class, float.class, float.class).newInstance(x, y, z);
        call(renderer, "playerToPos", new Class<?>[] {vector}, to);
    }

    private static int blockId(String key) throws Exception {
        for (Object thing : ((Map<?, ?>) stat("mods.ModLoader", "byKey")).values())
            if (key.equals(String.valueOf(get(thing, "key"))))
                return ((Number) get(thing, "id")).intValue();
        throw new IllegalStateException("no block " + key);
    }

    private static java.io.File homeFile() throws Exception {
        Object app = stat("utils.ClassContainer", "main");
        java.io.File dir = (java.io.File) call(app, "getFilesDir", new Class<?>[] {});
        return new java.io.File(dir, "worm_home.txt");
    }

    private void forget() throws Exception {
        if (home != null) homeFile().delete();
        home = null;
        placed = null;
    }

    private void tick(Object renderer) throws Exception {
        long time = System.nanoTime();
        float seconds = Math.min((time - lastTime) / 1e9f, 0.1f);
        lastTime = time;

        boolean has = eggInHotbar(get(renderer, "gui1"));
        if (had != null && !had && has) spawn(renderer);
        had = has;

        List<Object> mobs = mobs(renderer);
        if (before != null) {
            for (Object mob : mobs)
                if (!before.contains(mob) && isSnake(mob) && !isWorm(mob)) {
                    add(mob);
                    before = null;
                    break;
                }
        }
        // A marked snake is a worm, even after the game has unloaded and re-created it.
        for (Object mob : mobs)
            if (!isDead(mob) && isSnake(mob) && !isWorm(mob) && mark(mob) == MARK) add(mob);

        Object player = get(renderer, "player");
        boolean attackNow = (Boolean) get(player, "atack_on");
        boolean swing = attackNow && !attacking;
        attacking = attackNow;

        for (Iterator<Worm> it = worms.iterator(); it.hasNext(); ) {
            Worm w = it.next();
            boolean dead = isDead(w.mob);
            if (dead || !mobs.contains(w.mob) || !isSnake(w.mob)) {
                release(w, dead);
                it.remove();
                continue;
            }
            Object model = get(get(w.mob, "thismob"), "esse");
            if (w.model != null && w.model != model) restore(w.model);
            w.model = model;
            shrunk.add(model);
            call(model, "setScale", new Class<?>[] {float.class}, 0.001f);
            setMark(w.mob, MARK);
            move(renderer, w, mobs, player, seconds);
            draw(renderer, w, player);
            if (swing) hitBody(w, player);
        }
        for (Object model : new ArrayList<Object>(shrunk))
            if (!inUse(model)) restore(model);
    }

    private boolean inUse(Object model) {
        for (Worm w : worms)
            if (w.model == model) return true;
        return false;
    }

    private void restore(Object model) throws Exception {
        call(model, "setScale", new Class<?>[] {float.class}, 1f);
        shrunk.remove(model);
    }

    private static boolean isDead(Object mob) throws Exception {
        return get(mob, "thismob") == null || (Boolean) get(mob, "morreu_externo") || hearts(mob) <= 0;
    }

    private void add(Object mob) throws Exception {
        Worm w = new Worm();
        w.mob = mob;
        w.x = x(mob);
        w.y = y(mob);
        worms.add(w);
    }

    private boolean isWorm(Object mob) {
        for (Worm w : worms)
            if (w.mob == mob) return true;
        return false;
    }

    // Crawls to the player, or to the closest mob when the player is far, and bites.
    private void move(Object renderer, Worm w, List<Object> mobs, Object player, float seconds) throws Exception {
        Object prey = null;
        // The player comes first; mobs only when the player is more than 20 blocks away.
        boolean playerFar = Math.hypot(x(player) - w.x, y(player) - w.y) > 200f;
        float best = Float.MAX_VALUE;
        for (Object mob : playerFar ? mobs : new ArrayList<Object>()) {
            if (mob == w.mob || isWorm(mob) || isDead(mob)) continue;
            float d = (float) Math.hypot(x(mob) - w.x, y(mob) - w.y);
            if (d < best) {
                best = d;
                prey = mob;
            }
        }
        float tx = prey != null ? x(prey) : x(player);
        float ty = prey != null ? y(prey) : y(player);
        float dx = tx - w.x, dy = ty - w.y;
        float distance = (float) Math.hypot(dx, dy);
        if (distance > 8f) {
            float step = Math.min(25f * seconds, distance - 8f);
            w.x += dx / distance * step;
            if (ground(renderer, w.x, w.y) || ground(renderer, w.x, w.y + 10f))
                w.y += dy / distance * step;
        }
        if (!ground(renderer, w.x, w.y) && !ground(renderer, w.x, w.y + 10f))
            w.y += 40f * seconds;

        buried(w.mob, true);
        call(w.mob, "setPosition", new Class<?>[] {float.class, float.class}, w.x, w.y);
        Object body = get(w.mob, "body");
        if (body != null) {
            call(body, "clearForces", new Class<?>[] {});
            call(body, "setLinearVelocity", new Class<?>[] {float.class, float.class}, 0f, 0f);
        }

        long now = System.nanoTime();
        if (distance < 16f && now - w.lastBite > 1200000000L) {
            w.lastBite = now;
            if (prey != null) damage(prey, 1000); // one bite kills a mob
            else call(player, "hurt", new Class<?>[] {int.class, boolean.class, boolean.class, boolean.class},
                    3, true, true, false);
            if (prey == null && Math.random() < 0.33) swallowed = true;
        }
    }

    // A swing next to any body piece hurts the worm (the head has the game's own hitbox).
    private void hitBody(Worm w, Object player) throws Exception {
        float px = x(player), py = y(player);
        if (Math.hypot(w.x - px, w.y - py) < 16f) return;
        for (int k = 1; k < PARTS; k++) {
            float[] p = behind(w, k * 10f, 1);
            if (distance(p, px, py) < 18f) {
                damage(w.mob, 2);
                return;
            }
        }
    }

    private static int mark(Object mob) throws Exception {
        return ((Number) get(get(mob, "thismob"), "seedAcao")).intValue();
    }

    private static void setMark(Object mob, int value) throws Exception {
        Object animal = get(mob, "thismob");
        for (Class<?> c = animal.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("seedAcao");
                f.setAccessible(true);
                f.setInt(animal, value);
                return;
            } catch (NoSuchFieldException e) {
            }
        }
    }

    private static void damage(Object mob, int amount) throws Exception {
        call(mob, "danoExterno", new Class<?>[] {int.class}, amount);
    }

    private static int hearts(Object mob) throws Exception {
        return ((Number) get(get(mob, "thismob"), "coracoes")).intValue();
    }

    private static boolean isSnake(Object mob) throws Exception {
        return ((Number) get(mob, "tipo")).intValue() == snake();
    }

    private static float x(Object o) throws Exception {
        return ((Number) get(get(o, "posJPCT"), "x")).floatValue();
    }

    private static float y(Object o) throws Exception {
        return ((Number) get(get(o, "posJPCT"), "y")).floatValue();
    }

    // Removes the drawn worm first, then gives the snake back to the game unchanged.
    private void release(Worm w, boolean dead) throws Exception {
        if (w.world != null) {
            Class<?> object = Class.forName("com.threed.jpct.Object3D");
            for (Object[] pair : w.parts)
                for (Object o : pair)
                    call(w.world, "removeObject", new Class<?>[] {object}, o);
        }
        if (w.model != null) restore(w.model);
        buried(w.mob, false);
        if (dead && get(w.mob, "thismob") != null) setMark(w.mob, 0);
    }

    private void draw(Object renderer, Worm w, Object player) throws Exception {
        if (w.world == null) createParts(renderer, w);
        if (w.trail.isEmpty() || distance(w.trail.getFirst(), w.x, w.y) >= 1f)
            w.trail.addFirst(new float[] {w.x, w.y});
        while (w.trail.size() > 100) w.trail.removeLast();
        int side = x(player) > w.x ? 1 : 0;

        // Pull the pieces towards the camera (and shrink them to match), so grass stays behind.
        Object camera = call(w.world, "getCamera", new Class<?>[] {});
        Object eye = call(camera, "getPosition", new Class<?>[] {});
        float cx = ((Number) get(eye, "x")).floatValue();
        float cy = ((Number) get(eye, "y")).floatValue();
        float cz = ((Number) get(eye, "z")).floatValue();

        for (int n = 0; n < PARTS; n++) {
            float[] p = behind(w, n * 10f, side);
            float z = -11f + n * 0.2f;
            float near = (cz - (-18f + n * 0.2f)) / (cz - z);
            if (!(near > 0.3f && near <= 1f)) near = 1f;
            float py = p[1] - (n == 0 ? 5f : 0f);
            for (int f = 0; f < 2; f++) {
                Object o = w.parts[n][f];
                call(o, "setVisibility", new Class<?>[] {boolean.class}, f == side);
                call(o, "setScale", new Class<?>[] {float.class}, near);
                call(o, "clearTranslation", new Class<?>[] {});
                call(o, "translate", new Class<?>[] {float.class, float.class, float.class},
                        cx + (p[0] - cx) * near, cy + (py - cy) * near, cz + (z - cz) * near);
            }
        }
    }

    // Point on the head's path that lies "length" units behind it.
    private static float[] behind(Worm w, float length, int side) {
        float x = w.x, y = w.y, left = length;
        for (float[] p : w.trail) {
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

    private void createParts(Object renderer, Worm w) throws Exception {
        texture("yellowHead", HEAD);
        texture("yellowBody", BODY);
        texture("yellowArch", ARCH);
        texture("yellowTail", TAIL);
        w.world = get(renderer, "world");
        for (int k = 0; k < PARTS; k++) {
            // Body pieces alternate between the smooth one and the arched one.
            String name = k == 0 ? "yellowHead" : k == PARTS - 1 ? "yellowTail"
                    : k % 2 == 0 ? "yellowArch" : "yellowBody";
            float size = k == 0 ? 30f : k == PARTS - 1 ? 28f : 32f;
            for (int f = 0; f < 2; f++) {
                w.parts[k][f] = quad(name, size, f == 1);
                call(w.world, "addObject", new Class<?>[] {w.parts[k][f].getClass()}, w.parts[k][f]);
            }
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
        Object player = get(renderer, "player");
        float px = x(player), py = y(player);
        before = mobs(renderer);
        Method m = renderer.getClass().getDeclaredMethod("summonMob",
                int.class, float.class, float.class, float.class);
        m.setAccessible(true);
        m.invoke(renderer, snake(), px, py, 3f);
        toast("\u0412\u044b \u043f\u0440\u0438\u0437\u0432\u0430\u043b\u0438 \u0447\u0435\u0440\u0432\u044f!");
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

    // The game removes a mob stuck inside blocks unless it is marked as carried.
    private static void buried(Object mob, boolean safe) throws Exception {
        Field f = mob.getClass().getDeclaredField("sendoCarregado");
        f.setAccessible(true);
        f.setBoolean(mob, safe);
    }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        return o.getClass().getMethod(name, types).invoke(o, args);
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
        "iVBORw0KGgoAAAANSUhEUgAAAIAAAACACAYAAADDPmHLAAAExklEQVR42u2dsW4UMRCGfeiQUFCEdGWqtNeGEw0dyiPwCAjR01FQ" +
        "UNDRI8Qj8AgRHQ0KadNSUZ6EUBASxdHgk7Nnj8f2+G6T+74KyNretWf+f+xdEecAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA" +
        "AAAAAABgvEx6dfz5/aOV//PZ+S/nnHOni0Mn/ZtE7PonL75OWMI2pi2LKy2i/1nJIksLnwsyDQTMJneYAhRA5NWz+Sol3xqsst+i" +
        "H/8sKd5+vJygAIAChB47zPZcVpaog6YYbMn8UhU5XeRrittWR0y1RZWVHKf6KA2cbdlHyhJj/d7E4MACsIC6LVUus7UZHcvU0jOC" +
        "XkVo6jlSfYZzeFPUAAVAAfpkdmlmhVkVjmXp3z2yXiqgb4IaTLUT0GIF0uTlJtbSDrZtH5K9jiUosAAsoH8W1GZx7vRxF6pgZSnD" +
        "U8ldnUKiAPuuALHXtpYZfbo4XF/fUltYnDqOuZAMTyG3WR+gANQAZVkXZnRpJtS+UdRmfUoldlkr1Iwdfm/RuzaYSguVmzytFVgv" +
        "QGl/0hdJY7eP4RbS2h6wgD1nEspN7A2dRgFy9tCiIhbbvxrbsBqrpL22raUKoAD7XgRabM1i2zxt5EvvGGLvByzuM78la3/v0aIc" +
        "ubaWdcG6CDyZz9zyyq4ir5kw6esjyz15SXBu811EbdCE322WBgMWwDlA+xbKen/fa7tWk8U9PlLpqWil9oACoABpTuYzd3G5dM45" +
        "t7y665xz679bZUOvjzd7+XPplrJmLkoL6FzBKKmA+ougcOFP5rP/QXH9mtn9v10fZkyyG7vn1l3DcDdVMyc+UUM+vXu8cs65py+/" +
        "TLAAuMYk/DDBZ3aY7Slr0CqG9oSv16dhrRZjcZ+xrNSqbes6pPBqgALsexEYZv0w8sII8z/TRp2/7ux8KbZJ1RNSf6VZoR2jpu4p" +
        "8eIapLmT1iunKL4umMYq/hZpkXYSvSYk7D82VulzxRZ+G2gXNGXZF5dL0cZj/WEBnAOUFR67RrrPlDrUZnFNu2EGbkN1Ylat7QsF" +
        "2HcFWP78s/7L8dFB10yV/DsXqbUZ0qu2KZkHbSFnXXttFKbBWm9YQOrC2YN71Q/U+lDaIBoj0u6qV6CG48QWGwuADdZnw+GJoGQF" +
        "33/8TmZjjZxJUd9SwJWMYVkEWthhbvxhdodrorXx52++cRIIg/8p1KtALorCiLPKmph6WClAabZbFo0tRV7qfofr49ejpIj3ChB9" +
        "T/zh9cOVZvFjN2IRAL2LPm1gpa7TFFg1siwllu9DukY7ll98LADi28AwQrwaaCNayo7hljKX7Vank9p+Yvfu29aekdRkv9QmV6BL" +
        "dhCuKwoAaQWQokaqD2oyLOdprWOkMkt7UNLi6b3UQmrv7zNUgljmowCgUwCNj7SoQhi9w6w8Pjpo9uDWKjzW1lq1rJAyXXUOYEFp" +
        "MGj3sJotUotkW0n88D5Lgq903JoFxwKgzQIsorLGMrTvJ1oKK8virlehaJH1KAD0qwG2VTv08OBd1wDDNtbZPuoAsAqQmhcjFm2l" +
        "BR3z7yLCArCA20mNpfis3affHoYCAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACMk38RjQWQrG3UZwAAAABJRU5E" +
        "rkJggg==";

    private static final String ARCH =
        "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";

    private static final String TAIL =
        "iVBORw0KGgoAAAANSUhEUgAAAIAAAACACAYAAADDPmHLAAADN0lEQVR42u3csW7UMBwH4BwCCYEQUkcm1q5Q8QCoj8AjIMTOxsDA" +
        "wDMg1EdBbCwIWLsyMZ6EEAiJoQwQcTW2YzvJ3ZV830bPTuLU/5+dcNB1AAAAAAAAAAAAAAAAAAAAAAAAAADshdW+XMibl/fOWvu+" +
        "fv/13J+Pj250Xdd19x+/W/kV511yCyTATio8VbVTVH6OVJAAzJUAJev4FJUfHmuK9HhxcrqSACzO5ZZOTx8eno2t3jF9x0gl0PHR" +
        "+fRayl5BAkiA+jU+rKLSatsnQwmU28/8T+kgASRA++6+psL7iuv7jNnB71q/B0qlyUVKCAkgAerX93DG1zzbh0mwzR3/XE8QQwnR" +
        "knTbShEJIAGme06v6RMmQUnfVEXXpNYUqVA6zjH7m81911DyjEkLCbBwJoAlYLdS0VyykRxaKmLtWpaebcotUaWbzpovxEgACbCf" +
        "M35br5FLkqf1WmL9UlXc8tfkQ31iL/DCVJAAS0+AMV/GnLvyStb0qR7lwlfUUz/+lb4Cn/vxO/x9SwB7gHhF1qxfNZU65ith629X" +
        "qgYXa39w/We20qdMolyaTLnHaUnIvo8EWHoCpCpys3o+nq6rZm1Jpd45PPjTdrd7j/46/l57+THCvuH9yp0nfex1VfvS+x5eU398" +
        "CbBwq/4tUs2MS82mXAW0VkTNeUsqsP+s5fw145tqjLkxtLQLr0kCeApol5rhsZ+Hs7GmElMzvrQSa9uOvQ8t5yrpM0UC9h48ebuS" +
        "AJgAloCKSA6jZf3lR/bgnz5//+dnt29dO/dZf8z+5yV9S8+32T78LHXtBzevjo7g3CZsaJy5MZaOIbzHm23D8UmApSdAOFvn2iyF" +
        "M7uk4ksrv6R9rCqiL1MGUm3zWENtYwmUOn/NGGvvR2zzJwH4nQD9jHj17O5Z7do7VE2xtqlj5RJhqG9LOtSsvbXmuodj7kfqPBLA" +
        "U0D7OlMzAx89/zD5v3TpUytV3bnrq9mDtFbZlKkSG9/QOEv+1xMJsHCrsJpanr+3Ue1zCVNkzNo75kmmJD3muK8SQALEK6FmNl+k" +
        "ikcCEEuA3JqowiUAAAAAAAAAAAAAAAAAAAAAAAAAAAAwp1/M9Ml28G5LNQAAAABJRU5ErkJggg==";
}
