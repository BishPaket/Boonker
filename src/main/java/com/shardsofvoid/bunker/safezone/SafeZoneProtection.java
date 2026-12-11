package com.shardsofvoid.bunker.safezone;

import com.shardsofvoid.bunker.config.BunkerConfig;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Защита безопасных зон: ломать и ставить блоки внутри зоны могут только операторы (уровень прав 2+).
 * Открывать двери, сундуки и станции можно всем — запрещено только менять сами блоки.
 * Кроме ломания и установки запрещены: вёдра (налить/набрать), обтёсывание/вспашка/тропинки инструментами,
 * вытаптывание грядок. Взрывы не разрушают блоки внутри зоны.
 */
public final class SafeZoneProtection {
    private SafeZoneProtection() {}

    public static void register(IEventBus game) {
        game.addListener(EventPriority.HIGHEST, BlockEvent.BreakEvent.class, SafeZoneProtection::onBreak);
        game.addListener(EventPriority.HIGHEST, BlockEvent.EntityPlaceEvent.class, SafeZoneProtection::onPlace);
        game.addListener(EventPriority.HIGHEST, BlockEvent.BlockToolModificationEvent.class, SafeZoneProtection::onToolModify);
        game.addListener(EventPriority.HIGHEST, BlockEvent.FarmlandTrampleEvent.class, SafeZoneProtection::onTrample);
        game.addListener(EventPriority.HIGHEST, PlayerInteractEvent.RightClickBlock.class, SafeZoneProtection::onRightClickBlock);
        game.addListener(EventPriority.HIGHEST, PlayerInteractEvent.RightClickItem.class, SafeZoneProtection::onRightClickItem);
        game.addListener(EventPriority.HIGHEST, ExplosionEvent.Detonate.class, SafeZoneProtection::onDetonate);
    }

    private static boolean enabled() {
        return BunkerConfig.SAFE_ZONE_PROTECT.get();
    }

    private static boolean admin(Entity entity) {
        return entity instanceof Player p && p.hasPermissions(2);
    }

    private static boolean protectedAt(LevelAccessor level, BlockPos pos) {
        return level instanceof ServerLevel sl && SafeZoneData.isSafe(sl, pos);
    }

    /** Запрещено ли этому существу менять блок в pos. Админы — всегда можно. */
    private static boolean denied(Entity entity, LevelAccessor level, BlockPos pos) {
        return enabled() && !admin(entity) && protectedAt(level, pos);
    }

    private static void tell(Entity entity) {
        if (entity instanceof ServerPlayer p) {
            p.displayClientMessage(Component.translatable("message.bunker.safe_zone.protected").withStyle(ChatFormatting.RED), true);
        }
    }

    private static void onBreak(BlockEvent.BreakEvent e) {
        if (denied(e.getPlayer(), e.getLevel(), e.getPos())) {
            e.setCanceled(true);
            tell(e.getPlayer());
        }
    }

    /** Установка блоков: игроком, мобом (эндермен), раздатчиком без существа — тоже запрещена. */
    private static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (denied(e.getEntity(), e.getLevel(), e.getPos())) {
            e.setCanceled(true);
            tell(e.getEntity());
        }
    }

    private static void onToolModify(BlockEvent.BlockToolModificationEvent e) {
        if (e.isSimulated() || e.getPlayer() == null) return;
        if (denied(e.getPlayer(), e.getLevel(), e.getPos())) {
            e.setCanceled(true);
            tell(e.getPlayer());
        }
    }

    private static void onTrample(BlockEvent.FarmlandTrampleEvent e) {
        if (denied(e.getEntity(), e.getLevel(), e.getPos())) e.setCanceled(true);
    }

    private static boolean isBucket(ItemStack stack) {
        return stack.getItem() instanceof BucketItem || stack.getItem() instanceof SolidBucketItem;
    }

    /** Вёдра по блоку: налить жидкость или набрать её (BreakEvent/PlaceEvent вёдра не вызывают). */
    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (!isBucket(e.getItemStack())) return;
        BlockPos hit = e.getPos();
        BlockPos side = hit.relative(e.getFace() != null ? e.getFace() : net.minecraft.core.Direction.UP);
        if (denied(e.getEntity(), e.getLevel(), hit) || denied(e.getEntity(), e.getLevel(), side)) {
            e.setCanceled(true);
            tell(e.getEntity());
        }
    }

    /** Ведро в воздух (по жидкости без попадания в блок) — проверяем, где стоит игрок. */
    private static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        if (!isBucket(e.getItemStack())) return;
        if (denied(e.getEntity(), e.getLevel(), e.getEntity().blockPosition())) {
            e.setCanceled(true);
            tell(e.getEntity());
        }
    }

    /** Взрывы (крипер, ТНТ, гранаты) не ломают блоки внутри зон; урон существам остаётся. */
    private static void onDetonate(ExplosionEvent.Detonate e) {
        if (!enabled() || !(e.getLevel() instanceof ServerLevel sl)) return;
        e.getAffectedBlocks().removeIf(p -> SafeZoneData.isSafe(sl, p));
    }
}
