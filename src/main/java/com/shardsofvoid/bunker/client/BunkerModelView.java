package com.shardsofvoid.bunker.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.language.I18n;

/**
 * Объёмная модель бункера для пульта: области — коробки, которые можно крутить мышью и приближать колесом.
 * Проекция ортографическая и считается на процессоре: каждая грань и ребро переводятся в экранные координаты,
 * сортируются от дальних к ближним и рисуются плоскими четырёхугольниками (алгоритм художника).
 * Так модели не нужен буфер глубины и она не спорит с остальным интерфейсом.
 */
public final class BunkerModelView {
    /** Коробка в мировых координатах блоков: [minX, minY, minZ, maxX, maxY, maxZ] включительно. */
    public record Box(int[] b, int fill, int edge, float alpha, boolean front, int face) {}

    // направления граней — как Direction.get3DDataValue: низ, верх, север, юг, запад, восток
    private static final float[] SHADE = {0.55f, 1.0f, 0.8f, 0.8f, 0.68f, 0.68f};
    private static final int[][] NORMALS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    private float yaw = (float) Math.toRadians(-35);
    private float pitch = (float) Math.toRadians(32);
    private float zoom = 1f;

    // область на экране и проекция, пересчитываются в layout()
    private int vx, vy, vw, vh;
    private double cx, cy, cz;
    private float scale = 4f;

    private boolean dragging;
    private boolean dragged;
    private double pressX, pressY;

    public void reset() {
        yaw = (float) Math.toRadians(-35);
        pitch = (float) Math.toRadians(32);
        zoom = 1f;
    }

    public boolean contains(double mx, double my) {
        return mx >= vx && mx < vx + vw && my >= vy && my < vy + vh;
    }

    /** Подогнать центр и масштаб так, чтобы все коробки помещались в окно. */
    public void layout(int x, int y, int w, int h, List<Box> boxes) {
        vx = x;
        vy = y;
        vw = w;
        vh = h;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Box box : boxes) {
            int[] b = box.b();
            minX = Math.min(minX, b[0]);
            minY = Math.min(minY, b[1]);
            minZ = Math.min(minZ, b[2]);
            maxX = Math.max(maxX, b[3] + 1);
            maxY = Math.max(maxY, b[4] + 1);
            maxZ = Math.max(maxZ, b[5] + 1);
        }
        if (minX == Double.MAX_VALUE) {
            minX = minY = minZ = 0;
            maxX = maxY = maxZ = 8;
        }
        cx = (minX + maxX) / 2;
        cy = (minY + maxY) / 2;
        cz = (minZ + maxZ) / 2;
        double dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;
        double radius = Math.max(4, Math.sqrt(dx * dx + dy * dy + dz * dz) / 2);
        scale = (float) (Math.min(w, h) / (2.1 * radius) * zoom);
    }

    // ---------------------------------------------------------------- проекция

    /** Мир → вид: {x на экране, y на экране, глубина (больше — ближе к зрителю)}. */
    private float[] project(double wx, double wy, double wz) {
        double dx = wx - cx, dy = wy - cy, dz = wz - cz;
        double cyw = Math.cos(yaw), syw = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        double x1 = cyw * dx - syw * dz;
        double z1 = syw * dx + cyw * dz;
        double y2 = cp * dy - sp * z1;
        double z2 = sp * dy + cp * z1;
        return new float[] {(float) (vx + vw / 2.0 + x1 * scale), (float) (vy + vh / 2.0 - y2 * scale), (float) z2};
    }

    /** Глубина нормали в пространстве вида: > 0 — грань смотрит на зрителя. */
    private double facing(int[] n) {
        double cyw = Math.cos(yaw), syw = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        double z1 = syw * n[0] + cyw * n[2];
        return sp * n[1] + cp * z1;
    }

    /** Вид → мир: точка на экране и глубина вида. */
    private double[] unproject(double sx, double sy, double depth) {
        double x1 = (sx - vx - vw / 2.0) / scale;
        double y2 = (vy + vh / 2.0 - sy) / scale;
        double cyw = Math.cos(yaw), syw = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        double dy = cp * y2 + sp * depth;
        double z1 = -sp * y2 + cp * depth;
        double dx = cyw * x1 + syw * z1;
        double dz = -syw * x1 + cyw * z1;
        return new double[] {cx + dx, cy + dy, cz + dz};
    }

    /** Попадание луча из точки экрана: {номер коробки, грань} ближайшей, или null. */
    public int[] pick(double mx, double my, List<Box> boxes) {
        if (!contains(mx, my)) return null;
        double far = 10000;
        double[] o = unproject(mx, my, far);
        double[] o2 = unproject(mx, my, far - 1);
        double[] d = {o2[0] - o[0], o2[1] - o[1], o2[2] - o[2]};
        double best = Double.MAX_VALUE;
        int[] hit = null;
        for (int i = 0; i < boxes.size(); i++) {
            int[] b = boxes.get(i).b();
            double tIn = -Double.MAX_VALUE, tOut = Double.MAX_VALUE;
            int face = -1;
            boolean miss = false;
            for (int a = 0; a < 3 && !miss; a++) {
                double lo = b[a], hi = b[a + 3] + 1;
                if (Math.abs(d[a]) < 1e-9) {
                    if (o[a] < lo || o[a] > hi) miss = true;
                    continue;
                }
                double t0 = (lo - o[a]) / d[a], t1 = (hi - o[a]) / d[a];
                // вход через нижнюю грань оси, если луч идёт в плюс
                int f0 = axisFace(a, false), f1 = axisFace(a, true);
                if (t0 > t1) {
                    double t = t0;
                    t0 = t1;
                    t1 = t;
                    int f = f0;
                    f0 = f1;
                    f1 = f;
                }
                if (t0 > tIn) {
                    tIn = t0;
                    face = f0;
                }
                tOut = Math.min(tOut, t1);
                if (tIn > tOut) miss = true;
            }
            if (!miss && tIn < best) {
                best = tIn;
                hit = new int[] {i, face};
            }
        }
        return hit;
    }

    private static int axisFace(int axis, boolean max) {
        return switch (axis) {
            case 0 -> max ? 5 : 4;
            case 1 -> max ? 1 : 0;
            default -> max ? 3 : 2;
        };
    }

    // ---------------------------------------------------------------- мышь

    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !contains(mx, my)) return false;
        dragging = true;
        dragged = false;
        pressX = mx;
        pressY = my;
        return true;
    }

    public boolean mouseDragged(double mx, double my, double ddx, double ddy) {
        if (!dragging) return false;
        if (Math.abs(mx - pressX) + Math.abs(my - pressY) > 3) dragged = true;
        yaw += (float) (ddx * 0.012);
        pitch = (float) Math.max(Math.toRadians(-89), Math.min(Math.toRadians(89), pitch + ddy * 0.012));
        return true;
    }

    /** Отпустили кнопку: true, если это был щелчок, а не поворот. */
    public boolean mouseReleased() {
        boolean click = dragging && !dragged;
        dragging = false;
        return click;
    }

    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!contains(mx, my)) return false;
        zoom = (float) Math.max(0.4, Math.min(6, zoom * (delta > 0 ? 1.15 : 1 / 1.15)));
        return true;
    }

    // ---------------------------------------------------------------- отрисовка

    private record Prim(float depth, float[] xy, int color) {}

    public void render(GuiGraphics g, List<Box> boxes, List<int[]> markers, int[] markerColors, int hoverBox, int hoverFace) {
        g.fill(vx - 1, vy - 1, vx + vw + 1, vy + vh + 1, 0xFF0B0F13);
        g.fill(vx, vy, vx + vw, vy + vh, 0xFF151B21);
        List<Prim> prims = new ArrayList<>();
        groundGrid(prims, boxes);
        for (int i = 0; i < boxes.size(); i++) addBox(prims, boxes.get(i), i == hoverBox ? hoverFace : -1);
        for (int i = 0; i < markers.size(); i++) {
            int[] p = markers.get(i);
            if (p.length != 3) continue;
            float[] s = project(p[0] + 0.5, p[1] + 0.5, p[2] + 0.5);
            float r = Math.max(1.5f, scale * 0.35f);
            prims.add(new Prim(s[2] + 0.01f, new float[] {s[0] - r, s[1] - r, s[0] + r, s[1] - r, s[0] + r, s[1] + r, s[0] - r, s[1] + r},
                    markerColors[i]));
        }
        prims.sort((a, b) -> Float.compare(a.depth(), b.depth()));

        g.flush();
        g.enableScissor(vx, vy, vx + vw, vy + vh);
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Prim p : prims) {
            float[] v = p.xy();
            for (int k = 0; k < 8; k += 2) bb.addVertex(m, v[k], v[k + 1], 0).setColor((p.color() >> 16) & 0xFF, (p.color() >> 8) & 0xFF, p.color() & 0xFF, p.color() >>> 24);
        }
        MeshData mesh = bb.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        g.disableScissor();

        gizmo(g);
    }

    private void addBox(List<Prim> prims, Box box, int hoverFace) {
        int[] b = box.b();
        double x0 = b[0], y0 = b[1], z0 = b[2], x1 = b[3] + 1, y1 = b[4] + 1, z1 = b[5] + 1;
        double[][] c = {
                {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1},
                {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
        float[][] s = new float[8][];
        for (int i = 0; i < 8; i++) s[i] = project(c[i][0], c[i][1], c[i][2]);
        int[][] faces = {{0, 1, 2, 3}, {4, 7, 6, 5}, {0, 4, 5, 1}, {3, 2, 6, 7}, {0, 3, 7, 4}, {1, 5, 6, 2}};
        for (int f = 0; f < 6; f++) {
            boolean front = facing(NORMALS[f]) > 0;
            if (!front && !box.front()) continue;
            int[] q = faces[f];
            float depth = (s[q[0]][2] + s[q[1]][2] + s[q[2]][2] + s[q[3]][2]) / 4;
            int color = f == box.face() || f == hoverFace ? 0xFFFFD54A : box.fill();
            float alpha = box.alpha() * (front ? 1f : 0.5f);
            if (f == box.face() || f == hoverFace) alpha = Math.max(alpha, 0.55f);
            int shaded = shade(color, f == box.face() || f == hoverFace ? 1f : SHADE[f], alpha);
            prims.add(new Prim(depth, new float[] {s[q[0]][0], s[q[0]][1], s[q[1]][0], s[q[1]][1], s[q[2]][0], s[q[2]][1], s[q[3]][0], s[q[3]][1]},
                    shaded));
        }
        int[][] edges = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] e : edges) {
            // рёбра чуть ближе своих граней, чтобы не тонуть в заливке
            float depth = (s[e[0]][2] + s[e[1]][2]) / 2 + 0.05f;
            prims.add(new Prim(depth, line(s[e[0]], s[e[1]], 1.0f), box.edge()));
        }
    }

    /** Сетка «пола» под нижней областью, раз в 4 блока, чтобы было видно, где верх и низ. */
    private void groundGrid(List<Prim> prims, List<Box> boxes) {
        if (boxes.isEmpty()) return;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Box box : boxes) {
            int[] b = box.b();
            minX = Math.min(minX, b[0]);
            minY = Math.min(minY, b[1]);
            minZ = Math.min(minZ, b[2]);
            maxX = Math.max(maxX, b[3] + 1);
            maxZ = Math.max(maxZ, b[5] + 1);
        }
        int x0 = Math.floorDiv(minX - 4, 4) * 4, x1 = Math.floorDiv(maxX + 7, 4) * 4;
        int z0 = Math.floorDiv(minZ - 4, 4) * 4, z1 = Math.floorDiv(maxZ + 7, 4) * 4;
        double y = minY - 0.02;
        for (int x = x0; x <= x1; x += 4) {
            float[] a = project(x, y, z0), b = project(x, y, z1);
            prims.add(new Prim(-100000, line(a, b, 1f), 0xFF1F2A34));
        }
        for (int z = z0; z <= z1; z += 4) {
            float[] a = project(x0, y, z), b = project(x1, y, z);
            prims.add(new Prim(-100000, line(a, b, 1f), 0xFF1F2A34));
        }
    }

    /** Отрезок как тонкий четырёхугольник в экранных координатах. */
    private static float[] line(float[] a, float[] b, float width) {
        float dx = b[0] - a[0], dy = b[1] - a[1];
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float nx, ny;
        if (len < 1e-4f) {
            nx = width / 2;
            ny = 0;
        } else {
            nx = -dy / len * width / 2;
            ny = dx / len * width / 2;
        }
        return new float[] {a[0] + nx, a[1] + ny, b[0] + nx, b[1] + ny, b[0] - nx, b[1] - ny, a[0] - nx, a[1] - ny};
    }

    private static int shade(int argb, float k, float alpha) {
        int r = Math.min(255, (int) (((argb >> 16) & 0xFF) * k));
        int g = Math.min(255, (int) (((argb >> 8) & 0xFF) * k));
        int b = Math.min(255, (int) ((argb & 0xFF) * k));
        int a = Math.max(0, Math.min(255, (int) (alpha * 255)));
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** Значок осей в углу: X — восток, Y — вверх, Z — юг; подписи стран света. */
    private void gizmo(GuiGraphics g) {
        Font font = Minecraft.getInstance().font;
        int ox = vx + 18, oy = vy + vh - 18;
        double cyw = Math.cos(yaw), syw = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        String[] labels = {I18n.get("gui.bunker.planner.axis_x"), "↑", I18n.get("gui.bunker.planner.axis_z")};
        int[] colors = {0xFFE06060, 0xFF60D060, 0xFF6090FF};
        double[][] axes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int i = 0; i < 3; i++) {
            double[] a = axes[i];
            double x1 = cyw * a[0] - syw * a[2];
            double z1 = syw * a[0] + cyw * a[2];
            double y2 = cp * a[1] - sp * z1;
            int ex = (int) Math.round(ox + x1 * 11), ey = (int) Math.round(oy - y2 * 11);
            int steps = 11;
            for (int k = 0; k <= steps; k++) {
                int px = (int) Math.round(ox + x1 * k), py = (int) Math.round(oy - y2 * k);
                g.fill(px, py, px + 1, py + 1, colors[i]);
            }
            g.drawString(font, labels[i], ex - font.width(labels[i]) / 2 + (int) Math.signum(x1) * 3, ey - 4 - (y2 > 0 ? 3 : -3), colors[i], true);
        }
    }
}
