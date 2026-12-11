package com.shardsofvoid.bunker.client;

import java.util.ArrayList;
import java.util.List;

import com.shardsofvoid.bunker.network.BunkerActionPayload;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Пульт проектирования: слева миникарта бункера (сверху или сбоку), справа черновик новой комнаты —
 * к какой области примыкает, сторона, размер по X/Y/Z, смещение — и кнопка «Построить».
 * Все проверки и стройка — на сервере; экран лишь показывает присланное.
 */
public class PlannerScreen extends Screen {
    private static final int W = 372;
    private static final int H = 262;
    private static final int MAP_W = 200;
    private static final int MAP_H = 184;

    private final BlockPos pos;
    private CompoundTag data;
    private int left;
    private int top;

    // окно 3D-модели
    private int mapX;
    private int mapY;

    public PlannerScreen(BlockPos pos, CompoundTag data) {
        super(Component.translatable("gui.bunker.planner.title"));
        this.pos = pos;
        this.data = data;
    }

    public BlockPos pos() {
        return pos;
    }

    public void update(CompoundTag data) {
        this.data = data;
        rebuildWidgets();
    }

    private void send(String action, CompoundTag args) {
        args.putString("a", action);
        PacketDistributor.sendToServer(new BunkerActionPayload(pos, args));
    }

    private void send(String action) {
        send(action, new CompoundTag());
    }

    private void sendStep(String action, String key, int value) {
        CompoundTag t = new CompoundTag();
        t.putInt(key, value);
        send(action, t);
    }

    private void sendAxis(String action, int axis, int delta) {
        CompoundTag t = new CompoundTag();
        t.putInt("axis", axis);
        t.putInt("delta", delta);
        send(action, t);
    }

    @Override
    public void onClose() {
        send("close");
        super.onClose();
    }

    private static Component parse(String s) {
        if (s == null || s.isEmpty()) return Component.empty();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return Component.literal(s);
        try {
            Component c = Component.Serializer.fromJson(s, mc.level.registryAccess());
            return c == null ? Component.empty() : c;
        } catch (RuntimeException e) {
            return Component.literal(s);
        }
    }

    private boolean roomsMode() {
        return data.getInt("mode") == 1;
    }

    private int[] draftBounds() {
        return data.getIntArray(roomsMode() ? "edit" : "draft");
    }

    private int highlighted() {
        return data.getInt(roomsMode() ? "selected" : "target");
    }

    // ---------------------------------------------------------------- разметка

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        mapX = left + 8;
        mapY = top + 26;
        int px = left + 8 + MAP_W + 8;
        int y = top + 26;

        addRenderableWidget(Button.builder(Component.literal("✕"), b -> onClose()).bounds(left + W - 20, top + 4, 16, 16).build());
        Button modeButton = Button.builder(Component.translatable(roomsMode() ? "gui.bunker.planner.mode_new" : "gui.bunker.planner.mode_rooms"),
                b -> send("mode")).bounds(left + 150, top + 4, 96, 16).build();
        addRenderableWidget(modeButton);
        if (roomsMode()) {
            initRooms(px, y);
            return;
        }

        addRenderableWidget(Button.builder(Component.literal("◀"), b -> sendStep("target", "step", -1)).bounds(px, y + 10, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> sendStep("target", "step", 1)).bounds(px + 136, y + 10, 14, 14).build());
        y += 30;
        addRenderableWidget(Button.builder(Component.literal("◀"), b -> sendStep("side", "step", -1)).bounds(px, y + 10, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> sendStep("side", "step", 1)).bounds(px + 136, y + 10, 14, 14).build());
        y += 30;
        int[] size = data.getIntArray("size");
        for (int axis = 0; axis < 3; axis++) {
            int ax = axis;
            int max = axis == 1 ? data.getInt("maxV") : data.getInt("maxH");
            Button minus = Button.builder(Component.literal("−"), b -> sendAxis("size", ax, -1)).bounds(px + 104, y, 22, 14).build();
            Button plus = Button.builder(Component.literal("+"), b -> sendAxis("size", ax, 1)).bounds(px + 128, y, 22, 14).build();
            if (size.length == 3) {
                minus.active = size[axis] > 3;
                plus.active = size[axis] < max;
            }
            addRenderableWidget(minus);
            addRenderableWidget(plus);
            y += 16;
        }
        y += 4;
        boolean vertical = "up".equals(data.getString("side")) || "down".equals(data.getString("side"));
        Button u1 = Button.builder(Component.literal("◀"), b -> sendAxis("offset", 0, -1)).bounds(px + 58, y, 22, 14).build();
        Button u2 = Button.builder(Component.literal("▶"), b -> sendAxis("offset", 0, 1)).bounds(px + 82, y, 22, 14).build();
        Button v1 = Button.builder(Component.literal(vertical ? "▲" : "▼"), b -> sendAxis("offset", 1, -1)).bounds(px + 106, y, 22, 14).build();
        Button v2 = Button.builder(Component.literal(vertical ? "▼" : "▲"), b -> sendAxis("offset", 1, 1)).bounds(px + 128, y, 22, 14).build();
        Tooltip tu = Tooltip.create(Component.translatable("gui.bunker.planner.offset_u"));
        Tooltip tv = Tooltip.create(Component.translatable(vertical ? "gui.bunker.planner.offset_v_flat" : "gui.bunker.planner.offset_v"));
        u1.setTooltip(tu);
        u2.setTooltip(tu);
        v1.setTooltip(tv);
        v2.setTooltip(tv);
        addRenderableWidget(u1);
        addRenderableWidget(u2);
        addRenderableWidget(v1);
        addRenderableWidget(v2);

        int by = top + H - 24;
        addRenderableWidget(Button.builder(Component.translatable("gui.bunker.planner.reset_view"), b -> model.reset())
                .bounds(left + 8, by, 98, 20).build());
        previewButton = addRenderableWidget(Button.builder(previewLabel(), b -> {
            if (ClientState.highlightVisible()) {
                ClientState.hideHighlight();
            } else {
                ClientState.highlightMuted = false;
                send("preview");
            }
        }).bounds(left + 110, by, 98, 20).build());
        Button build = Button.builder(Component.translatable("gui.bunker.planner.confirm").withStyle(ChatFormatting.BOLD), b -> send("build"))
                .bounds(px, by, 150, 20).build();
        build.active = !data.contains("error") && data.contains("draft");
        if (data.contains("error")) build.setTooltip(Tooltip.create(parse(data.getString("error"))));
        addRenderableWidget(build);
    }

    private Button previewButton;

    private static Component previewLabel() {
        return Component.translatable(ClientState.highlightVisible() ? "gui.bunker.button.hide_bounds" : "gui.bunker.planner.preview");
    }

    @Override
    public void tick() {
        super.tick();
        if (previewButton != null) previewButton.setMessage(previewLabel());
    }

    private static final String[] WALL_KEYS = {"down", "up", "north", "south", "west", "east"};

    /** Режим «Комнаты»: выбор области, стены ± и «Перестроить», «Улучшить». */
    private void initRooms(int px, int y) {
        addRenderableWidget(Button.builder(Component.literal("◀"), b -> { pickedWall = -1; sendStep("pick", "step", -1); }).bounds(px, y + 10, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> { pickedWall = -1; sendStep("pick", "step", 1); }).bounds(px + 136, y + 10, 14, 14).build());
        y += 40;
        byte[] shared = data.getByteArray("shared");
        for (int d = 0; d < 6; d++) {
            int dir = d;
            int cx = px + (d % 2) * 76;
            int cy = y + (d / 2) * 16;
            Button minus = Button.builder(Component.literal("−"), b -> wall(dir, -1)).bounds(cx + 34, cy, 18, 14).build();
            Button plus = Button.builder(Component.literal("+"), b -> wall(dir, 1)).bounds(cx + 54, cy, 18, 14).build();
            int size = wallSize(dir);
            int max = dir < 2 ? data.getInt("selMaxV") : data.getInt("selMaxH");
            minus.active = size > 3;
            plus.active = max <= 0 || size < max;
            if (dir < shared.length && shared[dir] != 0) {
                minus.active = false;
                plus.active = false;
                Tooltip t = Tooltip.create(Component.translatable("gui.bunker.size.shared_wall"));
                minus.setTooltip(t);
                plus.setTooltip(t);
            }
            addRenderableWidget(minus);
            addRenderableWidget(plus);
        }
        y += 52;
        Button reset = Button.builder(Component.translatable("gui.bunker.button.reset"), b -> send("reset")).bounds(px, y, 150, 16).build();
        reset.active = data.contains("edit");
        addRenderableWidget(reset);

        int by = top + H - 24;
        addRenderableWidget(Button.builder(Component.translatable("gui.bunker.planner.reset_view"), b -> model.reset())
                .bounds(left + 8, by, 98, 20).build());
        previewButton = addRenderableWidget(Button.builder(previewLabel(), b -> {
            if (ClientState.highlightVisible()) {
                ClientState.hideHighlight();
            } else {
                ClientState.highlightMuted = false;
                send("show");
            }
        }).bounds(left + 110, by, 98, 20).build());
        Button rebuild = Button.builder(Component.translatable("gui.bunker.planner.confirm").withStyle(ChatFormatting.BOLD), b -> send("rebuild"))
                .bounds(px, by, 150, 20).build();
        rebuild.active = data.contains("edit") && !data.contains("error");
        if (data.contains("error")) rebuild.setTooltip(Tooltip.create(parse(data.getString("error"))));
        addRenderableWidget(rebuild);
    }

    /** Внутренний размер выбранной области (с учётом черновика правки) по оси стены dir. */
    private int wallSize(int dir) {
        int[] b = data.getIntArray("edit");
        if (b.length != 6) {
            ListTag areas = data.getList("areas", Tag.TAG_COMPOUND);
            int i = data.getInt("selected");
            b = i < areas.size() ? areas.getCompound(i).getIntArray("b") : new int[0];
        }
        if (b.length != 6) return 0;
        int axis = dir < 2 ? 1 : dir < 4 ? 2 : 0;
        return b[axis + 3] - b[axis] + 1;
    }

    private void wall(int dir, int delta) {
        pickedWall = dir;
        CompoundTag t = new CompoundTag();
        t.putInt("dir", dir);
        t.putInt("delta", delta);
        send("wall", t);
    }

    private void renderRoomsPanel(GuiGraphics g, int px, int y) {
        g.drawString(font, Component.translatable("gui.bunker.planner.room"), px, y, 0xFFAAAAAA, false);
        String name = font.plainSubstrByWidth(parse(data.getString("selName")).getString(), 116);
        g.drawCenteredString(font, name, px + 75, y + 13, 0xFFFFD54A);
        y += 28;
        line(g, Component.translatable("gui.bunker.planner.room_info", data.getString("selSize"), data.getInt("selFe"),
                Component.translatable(data.getBoolean("selSealed") ? "gui.bunker.area.sealed_short" : "gui.bunker.area.leak_short")),
                px, y, data.getBoolean("selSealed") ? 0xFFCCCCCC : 0xFFFF6B6B);
        y += 12;
        for (int d = 0; d < 6; d++) {
            int cx = px + (d % 2) * 76;
            int cy = y + (d / 2) * 16;
            g.drawString(font, Component.translatable("gui.bunker.planner.wall." + WALL_KEYS[d]), cx, cy + 3, d == pickedWall ? 0xFFFFD54A : 0xFFFFFFFF, false);
        }
        y += 52 + 20;
        if (data.contains("edit")) {
            line(g, Component.translatable("gui.bunker.planner.summary_new", data.getString("editSize"), data.getInt("editFe")), px, y, 0xFF8FD3FF);
            y += 10;
        }
        line(g, Component.translatable("gui.bunker.size.limits", data.getInt("selMaxH"), data.getInt("selMaxV")), px, y, 0xFF777777);
        y += 10;
        if (data.contains("metal")) {
            int need = data.getInt("metal"), have = data.getInt("metalHave");
            line(g, Component.translatable("gui.bunker.planner.metal", need, have), px, y, have >= need ? 0xFF7CDB7C : 0xFFFF6B6B);
            y += 10;
            line(g, Component.translatable("gui.bunker.planner.dig", data.getInt("dig")), px, y, 0xFFCCCCCC);
        }
    }

    // ---------------------------------------------------------------- 3D-модель

    private final BunkerModelView model = new BunkerModelView();
    /** Стена, выбранная щелчком по грани в режиме «Комнаты» (-1 — нет). Только для подсветки. */
    private int pickedWall = -1;

    private static int statusColor(String status) {
        return switch (status) {
            case "core" -> 0xFF4A86C8;
            case "on" -> 0xFF4FAF6A;
            case "manual_off" -> 0xFF6A6A6A;
            default -> 0xFFB04A4A;
        };
    }

    /** Коробки для модели: сначала все области бункера (по индексу), последней — черновик или изменённая область. */
    private List<BunkerModelView.Box> boxes() {
        List<BunkerModelView.Box> list = new ArrayList<>();
        ListTag areas = data.getList("areas", Tag.TAG_COMPOUND);
        int hl = highlighted();
        boolean editing = roomsMode() && data.getIntArray("edit").length == 6;
        for (int i = 0; i < areas.size(); i++) {
            CompoundTag c = areas.getCompound(i);
            int[] b = c.getIntArray("b");
            if (b.length != 6) b = new int[6];
            boolean sel = i == hl;
            // изменяемую область показываем бледнее: её новый вид — оранжевая коробка поверх
            float alpha = sel && editing ? 0.25f : 0.78f;
            int face = sel && roomsMode() && !editing ? pickedWall : -1;
            list.add(new BunkerModelView.Box(b, statusColor(c.getString("status")), sel ? 0xFFFFD54A : 0xFF0E1419, alpha, false, face));
        }
        int[] draft = draftBounds();
        if (draft.length == 6) {
            boolean ok = !data.contains("error");
            list.add(new BunkerModelView.Box(draft, ok ? 0xFFFFA040 : 0xFFFF4040, ok ? 0xFFFFC070 : 0xFFFF7070, 0.38f, true,
                    roomsMode() ? pickedWall : -1));
        }
        return list;
    }

    private void renderModel(GuiGraphics g, int mouseX, int mouseY) {
        List<BunkerModelView.Box> boxes = boxes();
        model.layout(mapX, mapY, MAP_W, MAP_H, boxes);
        int[] hit = model.pick(mouseX, mouseY, boxes);
        int hoverBox = -1, hoverFace = -1;
        if (hit != null && roomsMode() && isSelectedBox(hit[0], boxes.size())) {
            hoverBox = hit[0];
            hoverFace = hit[1];
        }
        List<int[]> markers = List.of(data.getIntArray("core"), data.getIntArray("console"), data.getIntArray("player"));
        model.render(g, boxes, markers, new int[] {0xFFFFFFFF, 0xFF59E0FF, 0xFFFFE066}, hoverBox, hoverFace);
        g.drawString(font, Component.translatable("gui.bunker.planner.model_hint"), mapX + 34, mapY + MAP_H - 10, 0xFF667788, false);
        if (hit != null) {
            ListTag areas = data.getList("areas", Tag.TAG_COMPOUND);
            Component name = hit[0] < areas.size() ? parse(areas.getCompound(hit[0]).getString("name"))
                    : Component.translatable(roomsMode() ? "gui.bunker.planner.edited" : "gui.bunker.planner.new_room");
            if (hoverFace >= 0) {
                name = Component.empty().append(name).append(" · ").append(Component.translatable("gui.bunker.planner.wall." + WALL_KEYS[hoverFace]));
            }
            g.renderTooltip(font, name, mouseX, mouseY);
        }
    }

    /** Коробка — выбранная область или её изменённый вид. */
    private boolean isSelectedBox(int i, int count) {
        boolean editing = data.getIntArray("edit").length == 6;
        return editing ? i == count - 1 : i == highlighted();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (model.mouseClicked(mouseX, mouseY, button)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (model.mouseDragged(mouseX, mouseY, dragX, dragY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && model.mouseReleased()) {
            // щелчок без поворота: выбрать область, а в режиме «Комнаты» по выбранной — её стену
            List<BunkerModelView.Box> boxes = boxes();
            int[] hit = model.pick(mouseX, mouseY, boxes);
            ListTag areas = data.getList("areas", Tag.TAG_COMPOUND);
            if (hit != null) {
                if (roomsMode() && isSelectedBox(hit[0], boxes.size())) {
                    pickedWall = hit[1];
                } else if (hit[0] < areas.size()) {
                    pickedWall = -1;
                    sendStep("select", "index", hit[0]);
                }
            }
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (model.mouseScrolled(mouseX, mouseY, scrollY)) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    // ---------------------------------------------------------------- отрисовка

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(left, top, left + W, top + H, 0xD0101418);
        g.fill(left, top, left + W, top + 1, 0xFF4A7BA0);
        g.fill(left, top + 22, left + W, top + 23, 0xFF2A3B4A);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, title, left + 8, top + 8, 0xFFFFFFFF, true);
        renderModel(g, mouseX, mouseY);
        Component rooms = Component.translatable("gui.bunker.rooms", data.getInt("rooms"), data.getInt("roomLimit"));
        g.drawString(font, rooms, left + W - 26 - font.width(rooms), top + 8, 0xFF8FD3FF, true);


        int px = left + 8 + MAP_W + 8;
        int y = top + 26;
        if (roomsMode()) {
            renderRoomsPanel(g, px, y);
            renderMessage(g);
            return;
        }
        ListTag areas = data.getList("areas", Tag.TAG_COMPOUND);
        int target = data.getInt("target");
        g.drawString(font, Component.translatable("gui.bunker.planner.attach"), px, y, 0xFFAAAAAA, false);
        if (target < areas.size()) {
            Component name = parse(areas.getCompound(target).getString("name"));
            String s = font.plainSubstrByWidth(name.getString(), 116);
            g.drawCenteredString(font, s, px + 75, y + 13, 0xFFFFD54A);
        }
        y += 30;
        g.drawString(font, Component.translatable("gui.bunker.planner.side"), px, y, 0xFFAAAAAA, false);
        g.drawCenteredString(font, Component.translatable("gui.bunker.size.dir." + data.getString("side")), px + 75, y + 13, 0xFFFFFFFF);
        y += 30;
        int[] size = data.getIntArray("size");
        String[] axes = {"x", "y", "z"};
        for (int i = 0; i < 3 && size.length == 3; i++) {
            g.drawString(font, Component.translatable("gui.bunker.planner.size_" + axes[i], size[i]), px, y + 3, 0xFFFFFFFF, false);
            y += 16;
        }
        y += 4;
        g.drawString(font, Component.translatable("gui.bunker.planner.offset"), px, y + 3, 0xFFAAAAAA, false);
        y += 20;

        // сводка
        if (data.contains("draft")) {
            line(g, Component.translatable("gui.bunker.planner.summary", data.getString("draftSize"), data.getInt("draftFe")), px, y, 0xFFCCCCCC);
            y += 10;
            line(g, Component.translatable("gui.bunker.size.limits", data.getInt("maxH"), data.getInt("maxV")), px, y, 0xFF777777);
            y += 10;
            if (data.contains("metal")) {
                int need = data.getInt("metal"), have = data.getInt("metalHave");
                line(g, Component.translatable("gui.bunker.planner.metal", need, have), px, y, have >= need ? 0xFF7CDB7C : 0xFFFF6B6B);
                y += 10;
                line(g, Component.translatable("gui.bunker.planner.dig", data.getInt("dig")), px, y, 0xFFCCCCCC);
                y += 10;
            }
            int lvl = data.getInt("roomItemLevel");
            line(g, lvl > 0 ? Component.translatable("gui.bunker.planner.room_item", com.shardsofvoid.bunker.radiation.RadiationSystem.roman(lvl))
                    : Component.translatable("gui.bunker.planner.room_item_none"), px, y, lvl > 0 ? 0xFF7CDB7C : 0xFFFF6B6B);
        }

        renderMessage(g);
    }

    private void renderMessage(GuiGraphics g) {
        int my = top + H - 38; // две строки сообщения над кнопками
        if (data.contains("msg")) {
            wrap(g, parse(data.getString("msg")), left + 8, my - 10, W - 16, data.getBoolean("msgOk") ? 0xFF7CDB7C : 0xFFFF6B6B);
        } else if (data.contains("error")) {
            wrap(g, parse(data.getString("error")), left + 8, my - 10, W - 16, 0xFFFFC857);
        }
    }

    private void line(GuiGraphics g, Component c, int x, int y, int color) {
        g.drawString(font, font.plainSubstrByWidth(c.getString(), 152), x, y, color, false);
    }

    private void wrap(GuiGraphics g, Component c, int x, int y, int w, int color) {
        List<FormattedCharSequence> lines = font.split(c, w);
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), x, y + i * 10, color, true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
