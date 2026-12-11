package com.shardsofvoid.bunker.radiation;

/** Источник защиты для HUD. */
public enum RadiationSource {
    /** IMMUNE — стартовый иммунитет новичка (bunker.starterKit). Новые значения — только в конец: номер уходит клиенту. */
    NONE, SUIT, BUNKER, SAFE_ZONE, IMMUNE;

    private static final RadiationSource[] VALUES = values();

    public static RadiationSource byId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : NONE;
    }
}
