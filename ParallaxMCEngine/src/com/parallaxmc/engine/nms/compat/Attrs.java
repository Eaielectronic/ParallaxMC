package com.parallaxmc.engine.nms.compat;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;

public final class Attrs {
    public static final Holder<Attribute> FRICTION = find("FRICTION_MODIFIER");
    public static final Holder<Attribute> AIR_DRAG = find("AIR_DRAG_MODIFIER");

    private Attrs() {
    }

    public static List<Holder<Attribute>> slide() {
        List<Holder<Attribute>> out = new ArrayList<>(2);
        if (FRICTION != null) {
            out.add(FRICTION);
        }
        if (AIR_DRAG != null) {
            out.add(AIR_DRAG);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Holder<Attribute> find(String name) {
        try {
            return (Holder<Attribute>) Attributes.class.getField(name).get(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
