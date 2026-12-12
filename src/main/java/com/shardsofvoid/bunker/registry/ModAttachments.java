package com.shardsofvoid.bunker.registry;

import java.util.List;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.shardsofvoid.bunker.BunkerMod;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Data attachments игрока (раздел 8.1). */
public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, BunkerMod.MODID);

    /** Доза радиации. Перенос при смерти делается вручную (radiation.resetOnDeath). */
    public static final Supplier<AttachmentType<Double>> RADIATION_DOSE = ATTACHMENTS.register("radiation_dose",
            () -> AttachmentType.builder(() -> 0.0).serialize(Codec.DOUBLE).build());

    /** Ядро уже выдано этому игроку. */
    public static final Supplier<AttachmentType<Boolean>> CORE_GIVEN = ATTACHMENTS.register("bunker_core_given",
            () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL).copyOnDeath().build());

    /** Стартовый набор (иммунитет, гермодверь, металл) уже выдан этому игроку. */
    public static final Supplier<AttachmentType<Boolean>> STARTER_KIT_GIVEN = ATTACHMENTS.register("bunker_starter_kit_given",
            () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL).copyOnDeath().build());

    /** Игровое время мира, до которого у игрока иммунитет к радиации (0 — нет). */
    public static final Supplier<AttachmentType<Long>> RAD_IMMUNE_UNTIL = ATTACHMENTS.register("radiation_immune_until",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG).copyOnDeath().build());

    /** UUID бункера игрока строкой; пустая строка — бункера нет. */
    public static final Supplier<AttachmentType<String>> BUNKER_ID = ATTACHMENTS.register("bunker_id",
            () -> AttachmentType.builder(() -> "").serialize(Codec.STRING).copyOnDeath().build());

    /** Предметы ядра, сохранённые при смерти (bunker.core.keepOnDeath). */
    public static final Supplier<AttachmentType<List<ItemStack>>> KEPT_ITEMS = ATTACHMENTS.register("kept_items",
            () -> AttachmentType.<List<ItemStack>>builder(() -> List.of()).serialize(ItemStack.CODEC.listOf()).build());

    /** Чанк: версия замены воды на загрязнённую (0 — ещё не заменяли). */
    public static final Supplier<AttachmentType<Integer>> DIRTY_WATER_PASS = ATTACHMENTS.register("dirty_water_pass",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).build());

    /** Имплант игрока: id узла вкладки «Имплант» → ранг. Сохраняется после смерти. */
    public static final Supplier<AttachmentType<java.util.Map<String, Integer>>> IMPLANT = ATTACHMENTS.register("implant",
            () -> AttachmentType.<java.util.Map<String, Integer>>builder(() -> java.util.Map.of())
                    .serialize(Codec.unboundedMap(Codec.STRING, Codec.INT)).copyOnDeath().build());

    /** Антирады из стартового набора уже выданы (отдельно от набора: его старые игроки уже получили). */
    public static final Supplier<AttachmentType<Boolean>> STARTER_ANTIRADS_GIVEN = ATTACHMENTS.register("bunker_starter_antirads_given",
            () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL).copyOnDeath().build());

    /** Чанк: сколько раз из источника обычной воды набирали бутылку (позиция блока → раз). */
    public static final Supplier<AttachmentType<java.util.Map<String, Integer>>> WATER_BOTTLE_USES = ATTACHMENTS.register("water_bottle_uses",
            () -> AttachmentType.<java.util.Map<String, Integer>>builder(() -> java.util.Map.of())
                    .serialize(Codec.unboundedMap(Codec.STRING, Codec.INT)).build());

    private ModAttachments() {}
}
