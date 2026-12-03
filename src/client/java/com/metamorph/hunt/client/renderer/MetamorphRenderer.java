package com.metamorph.hunt.client.renderer;

import com.metamorph.hunt.MetamorphHunt;
import com.metamorph.hunt.client.model.MetamorphModel;
import com.metamorph.hunt.entity.MetamorphEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;

import java.util.HashMap;
import java.util.Map;

public class MetamorphRenderer
        extends MobRenderer<MetamorphEntity, MetamorphEntityRenderState, MetamorphModel> {
    private static final Identifier TEXTURE = MetamorphHunt.id("textures/entity/metamorph.png");

    public MetamorphRenderer(EntityRendererProvider.Context context) {
        super(context, new MetamorphModel(context.bakeLayer(MetamorphModel.LAYER)), 0.5f);
    }
    private final Map<Integer, Entity> dummies = new HashMap<>();
    private final Map<Integer, MetamorphEntity.Form> dummyForms = new HashMap<>();

    @Override
    public void extractRenderState(MetamorphEntity entity, MetamorphEntityRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.disguise = null;

        MetamorphEntity.Form form = entity.getForm();
        int id = entity.getId();
        if (form == MetamorphEntity.Form.NONE) {
            dummies.remove(id);
            dummyForms.remove(id);
            return;
        }

        Entity dummy = dummies.get(id);
        if (dummy == null || dummyForms.get(id) != form) {
            dummy = createDummy(entity, form);
            if (dummy == null) {
                return;
            }
            dummies.put(id, dummy);
            dummyForms.put(id, form);
        }

        // манекен стоїть там, де Метаморф (для світла й тіней)
        dummy.setPos(entity.getX(), entity.getY(), entity.getZ());
        dummy.tickCount = entity.tickCount;

        EntityRenderState disguise =
                Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(dummy, partialTick);

        // поза й анімація ходьби беруться від Метаморфа
        if (disguise instanceof LivingEntityRenderState living) {
            living.ageInTicks = state.ageInTicks;
            living.bodyRot = state.bodyRot;
            living.yRot = state.yRot;
            living.xRot = state.xRot;
            living.walkAnimationPos = state.walkAnimationPos;
            living.walkAnimationSpeed = state.walkAnimationSpeed;
        }
        state.disguise = disguise;
    }

    @Override
    public void submit(MetamorphEntityRenderState state, PoseStack poseStack,
                       SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.disguise == null) {
            super.submit(state, poseStack, collector, camera);
        } else {
            submitDisguise(state.disguise, poseStack, collector, camera);
        }
    }

    private <S extends EntityRenderState> void submitDisguise(S disguise, PoseStack poseStack,
                                                              SubmitNodeCollector collector, CameraRenderState camera) {
        EntityRenderer<?, ? super S> renderer =
                Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(disguise);
        renderer.submit(disguise, poseStack, collector, camera);
    }

    private Entity createDummy(MetamorphEntity entity, MetamorphEntity.Form form) {
        String name = switch (form) {
            case FISH -> "cod";
            case ENDERMAN -> "enderman";
            case ZOMBIE -> "zombie";
            default -> null;
        };
        if (name == null) {
            return null;
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("minecraft", name));
        Entity dummy = type.create(entity.level(), EntitySpawnReason.LOAD);
        if (dummy != null) {
            dummy.setId(entity.getId());   // манекен не в мире, поэтому ID даём сами
        }
        return dummy;    }

    @Override
    public MetamorphEntityRenderState createRenderState() {
        return new MetamorphEntityRenderState();
    }

    @Override
    public Identifier getTextureLocation(MetamorphEntityRenderState state) {
        return TEXTURE;
    }
}
