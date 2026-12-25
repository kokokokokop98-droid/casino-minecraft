package com.example.casino;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Вся логика на сервере: клиент не может подделать деньги или результат. */
public class Games {
    private static final Random R = new Random();
    private static final long MAX = 1_000_000_000L;

    private static CompoundTag data(ServerPlayer p) {
        CompoundTag root = p.getPersistentData();
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        root.put(Player.PERSISTED_NBT_TAG, persisted); // переживает смерть
        CompoundTag c = persisted.getCompound("casino");
        persisted.put("casino", c);
        if (!c.contains("money")) c.putLong("money", 500);
        return c;
    }

    private static void add(CompoundTag d, long v) {
        d.putLong("money", d.getLong("money") + v);
    }

    public static void open(ServerPlayer p) {
        CompoundTag out = state(p, "");
        CompoundTag prices = new CompoundTag();
        Prices.get(p.server).forEach((item, price) ->
                prices.putLong(BuiltInRegistries.ITEM.getKey(item).toString(), price));
        out.put("prices", prices);
        PacketDistributor.sendToPlayer(p, new Net.State(out));
    }

    private static CompoundTag state(ServerPlayer p, String message) {
        CompoundTag out = data(p).copy();
        out.putString("msg", message);
        return out;
    }

    public static void handle(ServerPlayer p, Net.Action a) {
        if (!p.getInventory().contains(new ItemStack(CasinoMod.PHONE.get()))) return;
        CompoundTag d = data(p);
        CompoundTag extra = new CompoundTag();
        String msg = switch (a.name()) {
            case "buy" -> buy(p, d, a.arg(), a.amount());
            case "sell" -> sell(p, d, a.arg(), a.amount());
            case "roulette" -> roulette(d, a.amount(), a.arg(), extra);
            case "bj_deal" -> deal(d, a.amount());
            case "bj_hit" -> hit(d);
            case "bj_stand" -> stand(d);
            case "upgrade" -> upgrade(d, a.amount(), a.arg(), extra);
            case "slots" -> slots(d, a.amount(), extra);
            case "case" -> openCase(p, d, a.amount(), extra);
            case "pickaxe" -> pickaxe(d, a.amount(), extra);
            case "ck_start" -> chickenStart(d, a.amount(), a.arg());
            case "ck_step" -> chickenStep(d);
            case "ck_cash" -> chickenCash(d);
            default -> "";
        };
        CompoundTag out = state(p, msg);
        out.merge(extra);
        PacketDistributor.sendToPlayer(p, new Net.State(out));
    }

    private static boolean take(CompoundTag d, long bet) {
        if (bet < 1 || bet > MAX || bet > d.getLong("money")) return false;
        add(d, -bet);
        return true;
    }

    private static final String NO_MONEY = "Неверная ставка или не хватает денег";

    // ---------- рынок ----------
    private static String buy(ServerPlayer p, CompoundTag d, String id, long count) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || count < 1 || count > 64) return "";
        Item item = BuiltInRegistries.ITEM.get(rl);
        Long price = Prices.get(p.server).get(item);
        if (price == null) return "Этот предмет не продаётся";
        if (!take(d, price * count)) return "Не хватает денег";
        long left = count;
        while (left > 0) {
            int n = (int) Math.min(left, new ItemStack(item).getMaxStackSize());
            p.getInventory().placeItemBackInInventory(new ItemStack(item, n));
            left -= n;
        }
        return "Куплено за $" + price * count;
    }

    private static String sell(ServerPlayer p, CompoundTag d, String slotText, long count) {
        int slot;
        try { slot = Integer.parseInt(slotText); } catch (NumberFormatException e) { return ""; }
        if (slot < 0 || slot >= 36 || count < 1) return "";
        ItemStack stack = p.getInventory().getItem(slot);
        Long price = Prices.get(p.server).get(stack.getItem());
        if (stack.isEmpty() || price == null) return "Это нельзя продать";
        ItemStack clean = stack.copyWithCount(1);
        if (clean.isDamageableItem()) clean.setDamageValue(0);
        if (!ItemStack.isSameItemSameComponents(clean, new ItemStack(stack.getItem()))) {
            return "Зачарованные, переименованные и заполненные предметы не принимаются";
        }
        int n = (int) Math.min(count, stack.getCount());
        long value = price * n;
        if (stack.isDamageableItem()) {
            value = value * (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage();
        }
        long got = value * 9 / 10; // комиссия 10%
        stack.shrink(n);
        add(d, got);
        return "Продано за $" + got;
    }

    // ---------- рулетка ----------
    private static String roulette(CompoundTag d, long bet, String on, CompoundTag extra) {
        if (!List.of("red", "black", "even", "odd", "zero").contains(on)) return "";
        if (!take(d, bet)) return NO_MONEY;
        int n = R.nextInt(37);
        boolean red = List.of(1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36).contains(n);
        boolean win = switch (on) {
            case "red" -> red;
            case "black" -> n != 0 && !red;
            case "even" -> n != 0 && n % 2 == 0;
            case "odd" -> n % 2 == 1;
            default -> n == 0;
        };
        long prize = win ? bet * (on.equals("zero") ? 36 : 2) : 0;
        add(d, prize);
        extra.putInt("number", n);
        String color = n == 0 ? "зеро" : red ? "красное" : "чёрное";
        return "Выпало " + n + " (" + color + "). " + (win ? "Выигрыш $" + prize : "Проигрыш");
    }

    // ---------- блэкджек ----------
    private static int score(String hand) {
        int sum = 0, aces = 0;
        for (char c : hand.toCharArray()) {
            int v = c == 'A' ? 11 : "TJQK".indexOf(c) >= 0 ? 10 : c - '0';
            if (c == 'A') aces++;
            sum += v;
        }
        while (sum > 21 && aces-- > 0) sum -= 10;
        return sum;
    }

    private static char card() { return "A23456789TJQK".charAt(R.nextInt(13)); }

    private static String deal(CompoundTag d, long bet) {
        if (d.getLong("bjBet") > 0) return "Сначала доиграйте раздачу";
        if (!take(d, bet)) return NO_MONEY;
        d.putLong("bjBet", bet);
        d.putString("me", "" + card() + card());
        d.putString("dealer", "" + card());
        return score(d.getString("me")) == 21 ? stand(d) : "Ещё или хватит?";
    }

    private static String hit(CompoundTag d) {
        if (d.getLong("bjBet") <= 0) return "";
        d.putString("me", d.getString("me") + card());
        int s = score(d.getString("me"));
        if (s > 21) {
            d.putLong("bjBet", 0);
            return "Перебор! Проигрыш";
        }
        return s == 21 ? stand(d) : "Ещё или хватит?";
    }

    private static String stand(CompoundTag d) {
        long bet = d.getLong("bjBet");
        if (bet <= 0) return "";
        String me = d.getString("me"), dealer = d.getString("dealer");
        while (score(dealer) < 17) dealer += card();
        d.putString("dealer", dealer);
        d.putLong("bjBet", 0);
        int m = score(me), o = score(dealer);
        boolean myBj = m == 21 && me.length() == 2;
        boolean dealerBj = o == 21 && dealer.length() == 2;
        long prize;
        if (myBj && !dealerBj) prize = bet * 5 / 2;
        else if (dealerBj && !myBj) prize = 0;
        else if (o > 21 || m > o) prize = bet * 2;
        else if (m == o) prize = bet;
        else prize = 0;
        add(d, prize);
        return prize > bet ? "Победа! $" + prize : prize == bet ? "Ничья, ставка возвращена" : "Дилер выиграл";
    }

    // ---------- апгрейдер ----------
    private static String upgrade(CompoundTag d, long bet, String targetText, CompoundTag extra) {
        long target;
        try { target = Long.parseLong(targetText); } catch (NumberFormatException e) { return "Введите цель"; }
        if (target <= bet || target > MAX) return "Цель должна быть больше ставки";
        if (!take(d, bet)) return NO_MONEY;
        double chance = 0.95 * bet / target;
        boolean win = R.nextDouble() < chance;
        if (win) add(d, target);
        extra.putBoolean("upWin", win);
        return (win ? "Апгрейд удался! $" + target : "Не повезло") + String.format(" (шанс %.2f%%)", chance * 100);
    }

    // ---------- слоты ----------
    private static String slots(CompoundTag d, long bet, CompoundTag extra) {
        if (!take(d, bet)) return NO_MONEY;
        int[] weights = {30, 25, 20, 13, 9, 3};
        int[] pays = {8, 12, 20, 60, 150, 1000};
        int[] reel = new int[3];
        for (int i = 0; i < 3; i++) {
            int x = R.nextInt(100), s = 0;
            while (x >= weights[s]) x -= weights[s++];
            reel[i] = s;
        }
        long prize = 0;
        if (reel[0] == reel[1] && reel[1] == reel[2]) prize = bet * pays[reel[0]];
        else if (reel[0] == reel[1] || reel[1] == reel[2] || reel[0] == reel[2]) prize = bet / 4;
        add(d, prize);
        extra.putIntArray("reels", reel);
        return prize > 0 ? "Выигрыш $" + prize : "Мимо";
    }

    // ---------- кейсы ----------
    private static String openCase(ServerPlayer p, CompoundTag d, long cost, CompoundTag extra) {
        if (cost != 100 && cost != 1000 && cost != 10000) return "";
        if (!take(d, cost)) return "Не хватает денег";
        double x = R.nextDouble() * 100;
        double mult = x < 45 ? 0.2 : x < 70 ? 0.6 : x < 87 ? 1 : x < 96 ? 2 : x < 99.5 ? 5 : 20;
        long value = (long) (cost * mult);
        if (R.nextBoolean()) {
            List<Map.Entry<Item, Long>> fit = new ArrayList<>();
            for (var e : Prices.get(p.server).entrySet()) {
                long price = e.getValue();
                if (price <= value && price * 16 >= value) fit.add(e);
            }
            if (!fit.isEmpty()) {
                var e = fit.get(R.nextInt(fit.size()));
                ItemStack prize = new ItemStack(e.getKey());
                int n = (int) Math.min(value / e.getValue(), prize.getMaxStackSize());
                prize.setCount(n);
                extra.putString("caseItem", BuiltInRegistries.ITEM.getKey(e.getKey()).toString());
                String name = prize.getHoverName().getString();
                p.getInventory().placeItemBackInInventory(prize);
                return "Из кейса: " + name + " x" + n + " (≈$" + e.getValue() * n + ")";
            }
        }
        add(d, value);
        extra.putString("caseItem", BuiltInRegistries.ITEM.getKey(Items.EMERALD).toString());
        return "Из кейса: деньги $" + value;
    }

    // ---------- падающая кирка ----------
    // 0 камень, 1 уголь, 2 железо, 3 золото, 4 алмаз, 5 обсидиан, 6 TNT
    private static final int[] BLOCK_WEIGHT = {40, 22, 15, 8, 3, 7, 5};
    private static final int[] BLOCK_HARD = {1, 1, 1, 1, 1, 3, 0};
    private static final double[] BLOCK_PAY = {0, 0.08, 0.2, 0.5, 2.0, 0, 0};

    private static String pickaxe(CompoundTag d, long bet, CompoundTag extra) {
        if (!take(d, bet)) return NO_MONEY;
        int[] grid = new int[5 * 10];
        for (int i = 0; i < grid.length; i++) {
            int x = R.nextInt(100), b = 0;
            while (x >= BLOCK_WEIGHT[b]) x -= BLOCK_WEIGHT[b++];
            grid[i] = b;
        }
        int tier = R.nextInt(4);
        int durability = new int[]{3, 5, 7, 10}[tier];
        int col = 2;
        List<Integer> path = new ArrayList<>();
        double mult = 0;
        for (int row = 0; row < 10 && durability > 0; row++) {
            col = Math.max(0, Math.min(4, col + R.nextInt(3) - 1));
            int b = grid[row * 5 + col];
            path.add(col);
            if (b == 6) { // взрыв забирает соседние блоки в ряду
                if (col > 0) mult += BLOCK_PAY[grid[row * 5 + col - 1]];
                if (col < 4) mult += BLOCK_PAY[grid[row * 5 + col + 1]];
            }
            durability -= BLOCK_HARD[b];
            if (durability >= 0) mult += BLOCK_PAY[b];
        }
        long prize = Math.round(bet * mult);
        add(d, prize);
        extra.putIntArray("grid", grid);
        extra.putIntArray("path", path.stream().mapToInt(Integer::intValue).toArray());
        extra.putInt("tier", tier);
        return String.format("Множитель x%.2f: $%d", mult, prize);
    }

    // ---------- курица ----------
    public static final double[] SURVIVE = {0.92, 0.80, 0.65};

    public static double chickenMult(int level, int steps) {
        return 0.95 / Math.pow(SURVIVE[level], steps);
    }

    private static String chickenStart(CompoundTag d, long bet, String levelText) {
        if (d.getLong("ckBet") > 0) return "Игра уже идёт";
        int level = levelText.equals("2") ? 2 : levelText.equals("1") ? 1 : 0;
        if (!take(d, bet)) return NO_MONEY;
        d.putLong("ckBet", bet);
        d.putInt("ckStep", 0);
        d.putInt("ckLevel", level);
        d.putBoolean("ckDead", false);
        return "Курица на старте. Шагайте!";
    }

    private static String chickenStep(CompoundTag d) {
        if (d.getLong("ckBet") <= 0) return "";
        int level = d.getInt("ckLevel");
        if (R.nextDouble() >= SURVIVE[level]) {
            d.putLong("ckBet", 0);
            d.putBoolean("ckDead", true);
            return "Зомби съел курицу! Ставка сгорела";
        }
        int step = d.getInt("ckStep") + 1;
        d.putInt("ckStep", step);
        return step >= 15 ? chickenCash(d) : "Курица прошла дальше";
    }

    private static String chickenCash(CompoundTag d) {
        long bet = d.getLong("ckBet");
        int step = d.getInt("ckStep");
        if (bet <= 0 || step == 0) return "";
        long prize = Math.min(MAX, (long) (bet * chickenMult(d.getInt("ckLevel"), step)));
        add(d, prize);
        d.putLong("ckBet", 0);
        return "Забрали $" + prize;
    }
}
