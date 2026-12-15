package com.ew.ew;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import com.ew.ew.config.ConfigMigrator;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.config.EWConfig;
import com.ew.ew.config.EWTextConfig;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.item.EvilSlayingSword;
import com.ew.ew.item.SpellStaffItem;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.registry.EWAttributes;
import com.ew.ew.registry.EWEntities;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(EWMod.MODID)
public class EWMod {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "ew";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    // Create a Deferred Register to hold Blocks which will all be registered under the "ew" namespace
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    // Create a Deferred Register to hold Items which will all be registered under the "ew" namespace
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final java.util.Map<String, DeferredItem<Item>> RUNES = RuneItems.register(ITEMS);
    public static final DeferredBlock<Block> TABLE = BLOCKS.registerSimpleBlock("rune_table", p -> p.strength(2.5F));
    public static final DeferredItem<BlockItem> TABLE_ITEM = ITEMS.registerSimpleBlockItem("rune_table", TABLE);
    public static final DeferredItem<Item> SCROLL = ITEMS.registerItem("spell_scroll", p -> new com.ew.ew.item.ScrollItem(p.stacksTo(1)));
    public static final DeferredItem<Item> TEAR = ITEMS.registerItem("awakening_tear", p -> new com.ew.ew.item.MindRemedy(p.stacksTo(1),true));
    public static final DeferredItem<Item> CALM = ITEMS.registerItem("calm_draught", p -> new com.ew.ew.item.MindRemedy(p.stacksTo(16),false));
    // Create a Deferred Register to hold CreativeModeTabs which will all be registered under the "ew" namespace
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    // Creates a new Block with the id "ew:example_block", combining the namespace and path
    /** Cloud (クラウド)：灵魂级镰刀，封印/解封两态。 */
    public static final DeferredItem<com.ew.ew.item.CloudScythe> CLOUD = ITEMS.registerItem(
            "cloud",
            properties -> new com.ew.ew.item.CloudScythe(
                    com.ew.ew.item.CloudScythe.createProperties(properties)));

    /** Zero：灵魂级匕首，封印/解封两态。 */
    public static final DeferredItem<com.ew.ew.item.ZeroDagger> ZERO = ITEMS.registerItem(
            "zero",
            properties -> new com.ew.ew.item.ZeroDagger(
                    com.ew.ew.item.ZeroDagger.createProperties(properties)));

    /** 品质检测机：放入物品 → 扫描 30 tick → 输出品质与逐项得分。 */
    public static final DeferredBlock<Block> QUALITY_ANALYZER = BLOCKS.registerBlock(
            "quality_analyzer",
            com.ew.ew.block.QualityAnalyzerBlock::new,
            p -> p.mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .requiresCorrectToolForDrops());

    public static final DeferredItem<BlockItem> QUALITY_ANALYZER_ITEM =
            ITEMS.registerSimpleBlockItem("quality_analyzer", QUALITY_ANALYZER);

    public static final DeferredBlock<Block> EXAMPLE_BLOCK = BLOCKS.registerSimpleBlock("example_block", p -> p.mapColor(MapColor.STONE));
    // Creates a new BlockItem with the id "ew:example_block", combining the namespace and path
    public static final DeferredItem<BlockItem> EXAMPLE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("example_block", EXAMPLE_BLOCK);

    // Creates a new food item with the id "ew:example_id", nutrition 1 and saturation 2
    public static final DeferredItem<Item> EXAMPLE_ITEM = ITEMS.registerSimpleItem("example_item", p -> p.food(new FoodProperties.Builder()
            .alwaysEdible().nutrition(1).saturationModifier(2f).build()));

    // 斩恶之剑：ew:evil_slaying_sword
    // 属性修饰符 = 4.0（baseline）+ 0.0（材质加成）= 4.0，加上玩家自带 1.0 → 面板 5 点伤害
    // 攻速 = 4.0 + (-2.4) = 1.6，与原版剑一致
    public static final DeferredItem<EvilSlayingSword> EVIL_SLAYING_SWORD = ITEMS.registerItem(
            "evil_slaying_sword",
            properties -> new EvilSlayingSword(EvilSlayingSword.createProperties(properties)));

    // 学徒法杖：ew:apprentice_staff —— 魔法系统的容器
    // tierCap = 2（紫档），1 个法术槽
    public static final DeferredItem<SpellStaffItem> APPRENTICE_STAFF = ITEMS.registerItem(
            "apprentice_staff",
            properties -> new SpellStaffItem(SpellStaffItem.createProperties(properties), 2, 1));

    // Creates a creative tab with the id "ew:example_tab" for the example item, that is placed after the combat tab
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> EXAMPLE_TAB = CREATIVE_MODE_TABS.register("example_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.ew")) //The language key for the title of your CreativeModeTab
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> EXAMPLE_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(EXAMPLE_ITEM.get());// Add the example item to the tab. For your own tabs, this method is preferred over the event
                output.accept(EVIL_SLAYING_SWORD.get());// 斩恶之剑
                output.accept(APPRENTICE_STAFF.get());// 学徒法杖
                RUNES.values().forEach(rune -> output.accept(rune.get()));
                output.accept(TABLE_ITEM.get());
                output.accept(CALM.get());
                output.accept(TEAR.get());
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public EWMod(IEventBus modEventBus, ModContainer modContainer) {
        // 配置兼容层：必须在注册配置之前跑（版本迁移 / 坏文件备份）
        ConfigMigrator.run();

        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Register the Deferred Register to the mod event bus so blocks get registered
        com.ew.ew.registry.TaleMaterials.register(BLOCKS);
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so tabs get registered
        CREATIVE_MODE_TABS.register(modEventBus);

        // ---- 角色状态系统（精神力 / 理智 / 怪物化）----
        EWAttributes.ATTRIBUTES.register(modEventBus);
        EWAttachments.ATTACHMENTS.register(modEventBus);
        EWEntities.ENTITIES.register(modEventBus);
        com.ew.ew.registry.EWBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        com.ew.ew.registry.EWDataComponents.DATA_COMPONENTS.register(modEventBus);
        modEventBus.addListener(EWAttributes::onEntityAttributeModification);
        // S26.1 试手小怪的属性：必须挂在模组总线（不是 @SubscribeEvent 自动发现）。
        modEventBus.addListener(EWMod::onEntityAttributeCreation);
        // SERVER 配置：按实例保存、自动同步给客户端，客户端改不了数值
        modContainer.registerConfig(ModConfig.Type.SERVER, EWConfig.SPEC);
        // CLIENT 配置：只管画面（压暗层等），服务端不加载
        modContainer.registerConfig(ModConfig.Type.CLIENT, EWClientConfig.SPEC);
        // 文本单独一份：改台词不用碰数值。
        // 必须显式指定文件名，否则默认也叫 ew-server.toml，会和上面的数值配置撞名。
        modContainer.registerConfig(ModConfig.Type.SERVER, EWTextConfig.SPEC, "ew-text.toml");

        // Register ourselves for server and other game events we are interested in.
        // Note that this is necessary if and only if we want *this* class (EWMod) to respond directly to events.
        // Do not add this line if there are no @SubscribeEvent-annotated functions in this class, like onServerStarting() below.
        NeoForge.EVENT_BUS.register(this);

        // Register the item to a creative tab
        modEventBus.addListener(this::addCreative);

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    /** 注册 ew:trial_humanoid 的属性默认值（模组总线上手动监听）。 */
    private static void onEntityAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(EWEntities.TRIAL_HUMANOID.get(), TrialHumanoid.createAttributes().build());
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Some common setup code
        LOGGER.info("HELLO FROM COMMON SETUP");

        if (Config.LOG_DIRT_BLOCK.getAsBoolean()) {
            LOGGER.info("DIRT BLOCK >> {}", BuiltInRegistries.BLOCK.getKey(Blocks.DIRT));
        }

        LOGGER.info("{}{}", Config.MAGIC_NUMBER_INTRODUCTION.get(), Config.MAGIC_NUMBER.getAsInt());

        Config.ITEM_STRINGS.get().forEach((item) -> LOGGER.info("ITEM >> {}", item));
    }

    // Add the example block item to the building blocks tab
    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(CLOUD);
            event.accept(ZERO);
            event.accept(QUALITY_ANALYZER_ITEM);
            event.accept(EXAMPLE_BLOCK_ITEM);
        }
        // 斩恶之剑也放进原版战斗页签
        if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            event.accept(EVIL_SLAYING_SWORD);
        }
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    /** 玩家进服时把判定表推给他（检测台要靠它显示第三行）。 */
    @SubscribeEvent
    public void onPlayerLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            com.ew.ew.judge.JudgeSync.sendTo(player);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    com.ew.ew.net.SpellSyncPayload.current(player));
        }
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Do something when the server starts
        LOGGER.info("HELLO from server starting");

        // 修正符文的自检：声明了但执行层没接的，启动时点名。
        // 这条日志存在的原因只有一个——防止「价格涨了、效果没来」再次发生。
        for (com.ew.ew.spell.SpellDef def : com.ew.ew.spell.Spells.ALL) {
            var pending = def.pendingModifiers();
            if (!pending.isEmpty()) {
                LOGGER.warn("[EW] 构式 {} 声明了未实现的修正 {}，这些不计价",
                        def.id(), pending);
            }
        }
        // 判定表：服务器启动时加载一次，/ew judge reload 可重载
        com.ew.ew.judge.JudgeRegistry.reload();
        com.ew.ew.spell.SpellRegistry.reload();
        LOGGER.info("[EW] 判定表已加载：{} 条，来源 {}，问题 {} 个",
                com.ew.ew.judge.JudgeRegistry.all().size(),
                com.ew.ew.judge.JudgeRegistry.source(),
                com.ew.ew.judge.JudgeRegistry.warnings().size());
        LOGGER.info("[EW] 构式表已加载：{} 条（{}），问题 {} 个",
                com.ew.ew.spell.SpellRegistry.all().size(),
                com.ew.ew.spell.SpellRegistry.source(),
                com.ew.ew.spell.SpellRegistry.warnings().size());
    }
}
