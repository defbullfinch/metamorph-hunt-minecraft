package com.metamorph.hunt.entity;

import com.metamorph.hunt.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

public class MetamorphEntity extends PathfinderMob {

    // ---------- Форми ----------
    public enum Form {
        NONE(1.0f, 2.2f),
        FISH(0.5f, 0.4f),
        ENDERMAN(0.6f, 2.9f),
        ZOMBIE(0.6f, 1.95f);

        public final float width;
        public final float height;

        Form(float width, float height) {
            this.width = width;
            this.height = height;
        }

        public static Form byId(int id) {
            Form[] all = values();
            return id >= 0 && id < all.length ? all[id] : NONE;
        }

        public static Form fromType(EntityType<?> type) {
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
            return switch (id) {
                case "cod", "salmon" -> FISH;
                case "enderman" -> ENDERMAN;
                case "zombie" -> ZOMBIE;
                default -> NONE;
            };
        }
    }

    private static final EntityDataAccessor<Integer> FORM_ID =
            SynchedEntityData.defineId(MetamorphEntity.class, EntityDataSerializers.INT);

    private static final int FORM_TICKS = 1200;   // 1 хвилина в чужому вигляді
    private int formTicksLeft = 0;

    // ---------- Правило добивання ----------
    private static final float START_HP = 200f;
    private static final float ESCAPE_LIMIT = 6f;
    private static final float GRAY_HP = 20f;
    private static final float RED_HP = 10f;
    private static final float REGEN_TICKS = 200f;

    private float hiddenHp = START_HP;
    private int hits = 0;
    private int firstHitTick = -1;
    private int attempt = 1;
    private boolean fleeing = false;
    private boolean aggressive = false;

    public MetamorphEntity(EntityType<? extends MetamorphEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createMetamorphAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 200)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ATTACK_DAMAGE, 15)   // як базовий урон залізного голема
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    // ---------- Синхронізація форми ----------
    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FORM_ID, 0);
    }

    public Form getForm() {
        return Form.byId(this.entityData.get(FORM_ID));
    }

    private void setForm(Form form) {
        this.entityData.set(FORM_ID, form.ordinal());
        this.formTicksLeft = form == Form.NONE ? 0 : FORM_TICKS;
        this.refreshDimensions();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (FORM_ID.equals(accessor)) {
            this.refreshDimensions();
        }
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        if (this.entityData == null) {
            return super.getDefaultDimensions(pose);
        }
        Form form = getForm();
        return form == Form.NONE
                ? super.getDefaultDimensions(pose)
                : EntityDimensions.scalable(form.width, form.height);
    }

    // Риба дихає під водою
    @Override
    public boolean canBreatheUnderwater() {
        return getForm() == Form.FISH || super.canBreatheUnderwater();
    }

    // ---------- Поведінка ----------
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Player.class, 24f, 1.2, 1.6) {
            @Override
            public boolean canUse() {
                return fleeing && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return fleeing && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, true) {
            @Override
            public boolean canUse() {
                return aggressive && !fleeing && super.canUse();
            }
        });
        this.goalSelector.addGoal(3, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, true) {
            @Override
            public boolean canUse() {
                return aggressive && !fleeing && super.canUse();
            }
        });
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel serverLevel)) {
            return;
        }

        // Екстрена регенерація: форм немає, копіювати не можна
        if (fleeing) {
            regenerate(serverLevel);
            return;
        }

        Form form = getForm();
        if (form == Form.NONE) {
            if (tickCount % 10 == 0) {
                tryCopyNeighbour(serverLevel);
            }
            return;
        }

        formTicksLeft--;
        if (formTicksLeft <= 0) {
            setForm(Form.NONE);
            say(serverLevel, "Metamorph form: NONE");
            return;
        }
        applyAbilities(serverLevel, form);
    }

    private void regenerate(ServerLevel serverLevel) {
        hiddenHp = Math.min(START_HP, hiddenHp + START_HP / REGEN_TICKS);
        if (hiddenHp >= START_HP) {
            fleeing = false;
            aggressive = true;
            attempt++;
            hits = 0;
            firstHitTick = -1;
            say(serverLevel, "attempt №" + attempt);
        }
    }

    // Копіює сусіда впритул (до 1 блока), якщо це риба, ендермен або зомбі
    private void tryCopyNeighbour(ServerLevel serverLevel) {
        List<LivingEntity> near = serverLevel.getEntitiesOfClass(
                LivingEntity.class, getBoundingBox().inflate(1.0), e -> e != this);
        for (LivingEntity e : near) {
            Form f = Form.fromType(e.getType());
            if (f != Form.NONE) {
                setForm(f);
                say(serverLevel, "Metamorph form: " + f);
                return;
            }
        }
    }

    private void applyAbilities(ServerLevel serverLevel, Form form) {
        switch (form) {
            case FISH -> {
                // у воді швидший
                if (isInWater()) {
                    setDeltaMovement(getDeltaMovement().multiply(1.1, 1.0, 1.1));
                }
            }
            case ENDERMAN -> {
                // боїться води: телепортується геть
                if (tickCount % 10 == 0 && isInWaterOrRain()) {
                    teleportRandomly();
                }
            }
            case ZOMBIE -> {
                // горить на сонці (шкоди від вогню немає, див. hurtServer)
                if (tickCount % 20 == 0
                        && serverLevel.isBrightOutside()
                        && serverLevel.canSeeSky(blockPosition())
                        && !isInWaterOrRain()) {
                    igniteForSeconds(4);
                }
            }
            default -> {
            }
        }
    }

    private void teleportRandomly() {
        for (int i = 0; i < 16; i++) {
            double x = getX() + (getRandom().nextDouble() - 0.5) * 16;
            double z = getZ() + (getRandom().nextDouble() - 0.5) * 16;
            double y = getY();
            BlockPos pos = BlockPos.containing(x, y, z);
            boolean dry = level().getFluidState(pos).isEmpty();
            boolean ground = !level().getBlockState(pos.below()).isAir();
            boolean free = level().noCollision(this, getBoundingBox().move(x - getX(), 0, z - getZ()));
            if (dry && ground && free) {
                setPos(x, y, z);
                getNavigation().stop();
                return;
            }
        }
    }

    private void say(ServerLevel serverLevel, String text) {
        for (ServerPlayer p : serverLevel.players()) {
            p.sendSystemMessage(Component.literal(text));
        }
    }

    // ---------- Урон і правило втечі ----------
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (!(source.getEntity() instanceof Player player)) {
            // у вигляді зомбі вогонь шкоди не завдає
            if (getForm() == Form.ZOMBIE && source.is(DamageTypeTags.IS_FIRE)) {
                return false;
            }
            return super.hurtServer(level, source, amount);
        }
        if (fleeing) {
            return false;   // під час втечі й регенерації невразливий
        }

        hits++;
        if (hits == 1) {
            firstHitTick = tickCount;
        }
        hiddenHp -= amount;
        int seconds = (tickCount - firstHitTick) / 20;

        if (hiddenHp <= 0) {
            player.sendSystemMessage(Component.literal("Victory! Hits: " + hits + ", time: " + seconds + " sec"));
            this.kill(level);
        } else if (hiddenHp <= ESCAPE_LIMIT) {
            player.sendSystemMessage(Component.literal("Metamorph fled. Attempt №" + attempt + ", Hits: " + hits + ", time: " + seconds + " sec"));
            fleeing = true;
            aggressive = false;
            this.setTarget(null);
            setForm(Form.NONE);   // тікає у своєму вигляді
        } else {
            super.hurtServer(level, source, 0.1f);
            if (hiddenHp <= GRAY_HP) {
                playFadeEffect(level);
            }
            if (getForm() == Form.ENDERMAN && getRandom().nextFloat() < 0.3f) {
                teleportRandomly();
            }
        }
        return true;
    }
    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
        super.dropCustomDeathLoot(level, source, killedByPlayer);
        Item drop = switch (getForm()) {
            case FISH -> ModItems.INGREDIENT_FISH;
            case ENDERMAN -> ModItems.INGREDIENT_ENDERMAN;
            case ZOMBIE -> ModItems.INGREDIENT_ZOMBIE;
            default -> null;
        };
        if (drop != null) {
            this.spawnAtLocation(level, new ItemStack(drop));
        }
    }

    // Сірі пікселі нижче 20 HP, червоні нижче 10 HP
    private void playFadeEffect(ServerLevel level) {
        Block block = hiddenHp <= RED_HP ? Blocks.REDSTONE_BLOCK : Blocks.STONE;
        float closeness = (GRAY_HP - hiddenHp) / (GRAY_HP - ESCAPE_LIMIT);
        int count = 10 + (int) (closeness * 30);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, block.defaultBlockState()),
                getX(), getY() + getBbHeight() / 2, getZ(),
                count,
                getBbWidth() / 2, getBbHeight() / 3, getBbWidth() / 2,
                0.1);
    }
}