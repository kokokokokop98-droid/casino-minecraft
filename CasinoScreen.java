package com.example.casino;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class CasinoScreen extends Screen {
    private static final String[] TABS = {"Купить", "Продать", "Рулетка", "Блэкджек", "Апгрейд",
            "Слоты", "Кейсы", "Кирка", "Курица"};
    private static final int W = 320, H = 236, COLS = 16, ROWS = 5;

    private CompoundTag state = new CompoundTag();
    private CompoundTag prices = new CompoundTag();
    private int tab, x, y, anim, scroll, sellSlot = -1;
    private String bet = "100", target = "200", search = "", selected = "";
    private final List<String> found = new ArrayList<>();

    private CasinoScreen() {
        super(Component.literal("Казино"));
    }

    public static void receive(CompoundTag data) {
        Minecraft mc = Minecraft.getInstance();
        if (data.contains("prices")) {
            CasinoScreen s = new CasinoScreen();
            s.prices = data.getCompound("prices");
            s.state = data;
            s.filter();
            mc.setScreen(s);
        } else if (mc.screen instanceof CasinoScreen s) {
            s.state = data;
            if (data.contains("number") || data.contains("reels") || data.contains("upWin")
                    || data.contains("caseItem")) s.anim = 30;
            if (data.contains("path")) s.anim = data.getIntArray("path").length * 6 + 6;
            s.rebuildWidgets();
        }
    }

    private static ItemStack stack(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    private void filter() {
        found.clear();
        String q = search.toLowerCase(Locale.ROOT);
        for (String id : prices.getAllKeys()) {
            if (id.contains(q) || stack(id).getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) {
                found.add(id);
            }
        }
        found.sort(Comparator.naturalOrder());
        scroll = 0;
    }

    private long number(String s) {
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return 0; }
    }

    private void send(String name, long amount, String arg) {
        if (anim > 0) return; // ждём конца анимации
        PacketDistributor.sendToServer(new Net.Action(name, amount, arg));
    }

    private void button(String text, int bx, int by, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> action.run())
                .bounds(x + bx, y + by, w, 18).build());
    }

    private EditBox box(int bx, int by, int w, String value) {
        EditBox e = new EditBox(font, x + bx, y + by, w, 16, Component.empty());
        e.setMaxLength(32);
        e.setValue(value);
        addRenderableWidget(e);
        return e;
    }

    @Override
    protected void init() {
        x = (width - W) / 2;
        y = (height - H) / 2;
        for (int i = 0; i < TABS.length; i++) {
            int t = i;
            button(TABS[i], 4 + (i % 5) * 63, 4 + (i / 5) * 19, 60, () -> {
                if (anim > 0) return;
                tab = t;
                state.putString("msg", "");
                rebuildWidgets();
            });
        }
        if (tab >= 2 && tab != 6) {
            box(60, 194, 80, bet).setResponder(s -> bet = s);
        }
        switch (tab) {
            case 0 -> {
                EditBox e = box(8, 46, 160, search);
                e.setResponder(s -> { search = s; filter(); });
                setInitialFocus(e);
                button("<", 250, 45, 30, () -> scroll = Math.max(0, scroll - 1));
                button(">", 282, 45, 30, () -> scroll = Math.min(maxScroll(), scroll + 1));
                int i = 0;
                for (int n : new int[]{1, 16, 64}) {
                    button("Купить " + n, 8 + 102 * i++, 194, 98, () -> send("buy", n, selected));
                }
            }
            case 1 -> {
                button("Продать 1", 60, 194, 96, () -> send("sell", 1, "" + sellSlot));
                button("Продать стак", 164, 194, 96, () -> send("sell", 64, "" + sellSlot));
            }
            case 2 -> {
                String[] ids = {"red", "black", "even", "odd", "zero"};
                String[] names = {"Красное x2", "Чёрное x2", "Чёт x2", "Нечет x2", "Зеро x36"};
                for (int i = 0; i < 5; i++) {
                    String id = ids[i];
                    button(names[i], 4 + i * 63, 160, 60, () -> send("roulette", number(bet), id));
                }
            }
            case 3 -> {
                button("Раздать", 60, 160, 64, () -> send("bj_deal", number(bet), ""));
                button("Ещё", 128, 160, 64, () -> send("bj_hit", 0, ""));
                button("Хватит", 196, 160, 64, () -> send("bj_stand", 0, ""));
            }
            case 4 -> {
                box(214, 194, 90, target).setResponder(s -> target = s);
                double[] m = {1.5, 2, 5, 10};
                for (int i = 0; i < 4; i++) {
                    double k = m[i];
                    button("x" + k, 40 + i * 62, 130, 56, () -> {
                        target = "" + (long) (number(bet) * k);
                        rebuildWidgets();
                    });
                }
                button("Апгрейд!", 110, 160, 100, () -> send("upgrade", number(bet), target));
            }
            case 5 -> button("Крутить", 110, 160, 100, () -> send("slots", number(bet), ""));
            case 6 -> {
                int i = 0;
                for (int cost : new int[]{100, 1000, 10000}) {
                    button("Кейс $" + cost, 20 + 96 * i++, 160, 88, () -> send("case", cost, ""));
                }
            }
            case 7 -> button("Бросить кирку", 160, 193, 110, () -> send("pickaxe", number(bet), ""));
            case 8 -> {
                if (state.getLong("ckBet") > 0) {
                    button("Шаг вперёд", 60, 160, 96, () -> send("ck_step", 0, ""));
                    button("Забрать", 164, 160, 96, () -> send("ck_cash", 0, ""));
                } else {
                    String[] names = {"Легко", "Средне", "Хардкор"};
                    for (int i = 0; i < 3; i++) {
                        String level = "" + i;
                        button(names[i], 32 + i * 87, 160, 82, () -> send("ck_start", number(bet), level));
                    }
                }
            }
            default -> { }
        }
    }

    @Override
    public void tick() {
        if (anim > 0) anim--;
    }

    private int maxScroll() {
        return Math.max(0, (found.size() - 1) / COLS - ROWS + 1);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (tab == 0) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(sy)));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int col = (int) Math.floor((mx - x - 16) / 18);
        if (tab == 0) {
            int row = (int) Math.floor((my - y - 68) / 18);
            int i = (scroll + row) * COLS + col;
            if (col >= 0 && col < COLS && row >= 0 && row < ROWS && i < found.size()) {
                selected = found.get(i);
                return true;
            }
        } else if (tab == 1) {
            int c = (int) Math.floor((mx - x - 79) / 18);
            int row = (int) Math.floor((my - y - 70) / 18);
            if (c >= 0 && c < 9 && row >= 0 && row < 4) {
                sellSlot = row * 9 + c;
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        g.fill(x - 4, y - 4, x + W + 4, y + H + 4, 0xFF000000);
        g.fill(x, y, x + W, y + H, 0xFF14301F);
    }

    private void center(GuiGraphics g, String s, int cy, int color) {
        g.drawCenteredString(font, s, x + W / 2, y + cy, color);
    }

    private void big(GuiGraphics g, ItemStack item, int bx, int by, float scale) {
        g.pose().pushPose();
        g.pose().translate(x + bx, y + by, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(item, 0, 0);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        boolean busy = anim > 0;
        g.drawString(font, busy ? "Баланс: ..." : "Баланс: $" + state.getLong("money"), x + 8, y + 227, 0xFFD700);
        if (!busy) center(g, state.getString("msg"), 215, 0xFFFFFF);
        if (tab >= 2 && tab != 6) g.drawString(font, "Ставка:", x + 12, y + 198, 0xFFFFFF);
        int frame = anim / 2;
        switch (tab) {
            case 0 -> {
                for (int i = 0; i < COLS * ROWS && scroll * COLS + i < found.size(); i++) {
                    String id = found.get(scroll * COLS + i);
                    int ix = x + 16 + (i % COLS) * 18, iy = y + 68 + (i / COLS) * 18;
                    if (id.equals(selected)) g.fill(ix - 1, iy - 1, ix + 17, iy + 17, 0xFFFFD700);
                    g.renderItem(stack(id), ix, iy);
                }
                if (!selected.isEmpty()) {
                    center(g, stack(selected).getHoverName().getString() + ": $" + prices.getLong(selected),
                            170, 0x80FF80);
                }
            }
            case 1 -> {
                center(g, "Выберите предмет. Комиссия 10%", 52, 0xCCCCCC);
                var inv = minecraft.player.getInventory();
                for (int i = 0; i < 36; i++) {
                    int ix = x + 80 + (i % 9) * 18, iy = y + 71 + (i / 9) * 18;
                    g.fill(ix - 1, iy - 1, ix + 17, iy + 17, i == sellSlot ? 0xFFFFD700 : 0x80000000);
                    g.renderItem(inv.getItem(i), ix, iy);
                    g.renderItemDecorations(font, inv.getItem(i), ix, iy);
                }
                if (sellSlot >= 0 && !inv.getItem(sellSlot).isEmpty()) {
                    ItemStack s = inv.getItem(sellSlot);
                    long price = prices.getLong(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
                    center(g, s.getHoverName().getString() + ": $" + price * 9 / 10 + " за шт.", 160, 0x80FF80);
                }
            }
            case 2 -> {
                int n = busy ? (frame * 7) % 37 : state.getInt("number");
                big(g, new ItemStack(Items.ENDER_EYE), 136, 60, 3);
                center(g, state.contains("number") ? "§l" + n : "Сделайте ставку", 125, 0xFFFFFF);
            }
            case 3 -> {
                center(g, "Дилер: " + cards(state.getString("dealer")), 70, 0xFF8080);
                center(g, "Вы: " + cards(state.getString("me")), 100, 0x80FF80);
                center(g, "Блэкджек платит 3:2", 135, 0xAAAAAA);
            }
            case 4 -> {
                long b = number(bet), t = number(target);
                g.drawString(font, "Цель:", x + 175, y + 198, 0xFFFFFF);
                String chance = t > b && b > 0 ? String.format("Шанс: %.2f%%", 95.0 * b / t) : "Цель больше ставки";
                center(g, chance, 80, 0xFFFF80);
                if (busy) center(g, "█".repeat(1 + (30 - anim) % 15), 105, 0xFFD700);
            }
            case 5 -> {
                var icons = new net.minecraft.world.item.Item[]{Items.APPLE, Items.IRON_INGOT, Items.GOLD_INGOT,
                        Items.EMERALD, Items.DIAMOND, Items.NETHER_STAR};
                int[] reels = state.getIntArray("reels");
                for (int i = 0; i < 3; i++) {
                    int s = busy ? (frame + i * 2) % 6 : reels.length == 3 ? reels[i] : 5;
                    big(g, new ItemStack(icons[s]), 70 + i * 66, 75, 3);
                }
                center(g, "Три в ряд: x8 ... x1000, пара: x0.25", 140, 0xAAAAAA);
            }
            case 6 -> {
                ItemStack show = new ItemStack(Items.CHEST);
                if (state.contains("caseItem")) {
                    var pool = new net.minecraft.world.item.Item[]{Items.DIRT, Items.EMERALD, Items.DIAMOND,
                            Items.TOTEM_OF_UNDYING, Items.GOLD_INGOT};
                    show = busy ? new ItemStack(pool[frame % pool.length]) : stack(state.getString("caseItem"));
                }
                big(g, show, 136, 75, 3);
                center(g, "Внутри деньги или ванильные предметы", 140, 0xAAAAAA);
            }
            case 7 -> renderPickaxe(g);
            case 8 -> renderChicken(g);
            default -> { }
        }
    }

    private String cards(String hand) {
        if (hand.isEmpty()) return "-";
        int sum = 0, aces = 0;
        StringBuilder out = new StringBuilder();
        for (char c : hand.toCharArray()) {
            out.append(c == 'T' ? "10" : "" + c).append(' ');
            sum += c == 'A' ? 11 : "TJQK".indexOf(c) >= 0 ? 10 : c - '0';
            if (c == 'A') aces++;
        }
        while (sum > 21 && aces-- > 0) sum -= 10;
        return out + "(" + sum + ")";
    }

    private void renderPickaxe(GuiGraphics g) {
        int[] grid = state.getIntArray("grid");
        int[] path = state.getIntArray("path");
        if (grid.length != 50) {
            center(g, "Кирка падает и собирает руды. TNT взрывает соседей", 100, 0xCCCCCC);
            return;
        }
        var blocks = new net.minecraft.world.item.Item[]{Items.STONE, Items.COAL_ORE, Items.IRON_ORE,
                Items.GOLD_ORE, Items.DIAMOND_ORE, Items.OBSIDIAN, Items.TNT};
        var picks = new net.minecraft.world.item.Item[]{Items.WOODEN_PICKAXE, Items.STONE_PICKAXE,
                Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE};
        int shown = anim > 0 ? Math.max(0, path.length - anim / 6) : path.length;
        for (int row = 0; row < 10; row++) {
            for (int col = 0; col < 5; col++) {
                if (row < shown && path[row] == col) continue; // сломанный блок
                g.renderItem(new ItemStack(blocks[grid[row * 5 + col]]), x + 116 + col * 18, y + 43 + row * 14);
            }
        }
        if (shown > 0) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.renderItem(new ItemStack(picks[state.getInt("tier")]),
                    x + 116 + path[shown - 1] * 18, y + 43 + (shown - 1) * 14);
            g.pose().popPose();
        }
    }

    private void renderChicken(GuiGraphics g) {
        int step = state.getInt("ckStep"), level = state.getInt("ckLevel");
        boolean dead = state.getBoolean("ckDead");
        int first = Math.max(0, step - 2);
        for (int i = 0; i < 6; i++) {
            int s = first + i, ix = x + 20 + i * 48;
            g.fill(ix, y + 70, ix + 44, y + 120, 0xFF444444);
            if (s > 0) {
                g.drawCenteredString(font, String.format("x%.2f", Games.chickenMult(level, s)),
                        ix + 22, y + 125, 0xFFFF80);
            }
            int draw = dead ? step + 1 : step;
            if (s == draw) {
                g.renderItem(new ItemStack(dead ? Items.ZOMBIE_HEAD : Items.CHICKEN_SPAWN_EGG), ix + 14, y + 86);
            }
        }
        long b = state.getLong("ckBet");
        if (b > 0 && step > 0) {
            center(g, "Можно забрать: $" + (long) (b * Games.chickenMult(level, step)), 140, 0x80FF80);
        }
        center(g, "Шанс пройти шаг: 92% / 80% / 65%", 55, 0xAAAAAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
