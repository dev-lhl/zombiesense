package com.zombiesense.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.zombiesense.DifficultyPreset;
import com.zombiesense.HordeZombies;
import com.zombiesense.SenseConfig;
import com.zombiesense.WorldConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.FocusableTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.common.ModConfigSpec;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

/**
 * v5.0.0-beta.2 配置页（用户提议 5）：布局参考「连锁挖掘」——<b>没有顶部大标题</b>，左上角是侧栏标题
 * “僵尸感知 配置”，下面两个固定不滚动的分类按钮“基础选项 / 自定义选项”；右侧是参考原版视频设置的列表：
 * 一行两个按钮、滚轮上下滑动、小标题居中带下划线。
 *
 * <p>三种场景：</p>
 * <ul>
 *     <li><b>主页</b>（没进存档）：只有“全局状态”一行——其余选项都是存档级的，需进入存档后调整；</li>
 *     <li><b>单人 / 局域网主机</b>：侧栏 + 列表，页脚“还原默认配置 / 关闭 / 保存并关闭”；</li>
 *     <li><b>连接专用服务器</b>：选项可见但不可改（存档级配置由服务端持有），页脚只有“关闭”，并提示需在服务端修改。</li>
 * </ul>
 *
 * <p>按钮文案就是“名称：状态”（例如“僵尸：开”），不再另加左侧标签，避免 beta.1 的“僵尸　僵尸：开”重复。</p>
 *
 * <p><b>预设与自定义</b>：基础选项里的三个互斥按钮选中一个 {@link DifficultyPreset}，随存档保存。
 * 预设生效时，自定义选项里的控件照常显示、照常能改，只是改的是“自定义存的值”，要等切回【自定义】才生效。</p>
 *
 * <p>“关闭”丢弃改动：打开时记下所有值的快照，关闭时写回；“保存并关闭”把 LOCAL 与 SYNCED 两份配置写盘。
 * “还原默认配置”只还原本存档的局内选项（含预设回“自定义”），不动全局开关。</p>
 *
 * <p>beta.6：选中的分类 / 预设按钮仍是 inactive（置灰），但悬停光标改为小手（原版对 inactive 控件会给禁止符号）；
 * “彻底疯狂”按钮用地狱岩贴图平铺；高级数值改为直接填数字的输入框（原滑条不精确）。</p>
 *
 * <p>不用原版 {@code OptionsList}：它的行以 {@code screen.width / 2} 为中心定位，放在侧栏右侧时会错位，
 * 而且基类 {@code OptionsSubScreen.repositionElements} 会把列表拉回全屏宽度盖住侧栏（beta.1 截图里的遮挡就是这个原因）。
 * 这里用 {@link ConfigList} 自己按列表区域定位行，并覆盖 {@link #repositionElements()} 自行摆放列表。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ZombieSenseConfigScreen extends OptionsSubScreen {

    private static final Component TITLE = Component.translatable("zombiesense.config.title");
    /** 侧栏宽：只放得下标题和四个字分类按钮即可，给右侧列表让出空间（GUI 缩放 4 时屏幕只有 480 宽）。 */
    private static final int SIDEBAR_WIDTH = 100;
    private static final int SIDEBAR_GAP = 10;
    private static final int LIST_MARGIN = 8;
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_SPACING = 4;
    private static final int COLUMN_GAP = 10;
    private static final int HEADER_HEIGHT = 9;
    private static final int HEADER_PADDING = 8;
    private static final int SPACER_HEIGHT = 10;
    /** 行内容两侧留白，避免按钮压到列表背景边缘和滚动条。 */
    private static final int ROW_INNER_PADDING = 10;
    /**
     * 行宽里给滚动条留的额外余量。基类把滚动条画在 {@code getRowRight() + scrollbarWidth() + 2}
     * （宽 6），行又居中于列表，所以行宽必须比列表宽少至少 28 才不会被滚动条压住右列按钮。
     */
    private static final int SCROLLBAR_RESERVE = 8;
    /** 数字输入框宽。 */
    private static final int FIELD_WIDTH = 56;
    private static final int FIELD_GAP = 6;

    private enum Category {
        BASIC("zombiesense.config.category.basic"),
        CUSTOM("zombiesense.config.category.custom");

        final String key;

        Category(String key) {
            this.key = key;
        }

        Component label() {
            return Component.translatable(this.key);
        }
    }

    private final boolean inWorld;
    private final boolean editable;
    private Category category = Category.BASIC;
    /** 当前列表；为 null 表示尚未构建或已被 rebuild 丢弃。 */
    private ConfigList configList;
    /** 当前侧栏（仅局内）；与列表一样不走 layout，由 repositionElements() 自行摆放到左上角。 */
    private LinearLayout sidebar;

    // 打开时的快照：“关闭”时写回。
    private final boolean enabledAtOpen;
    private final boolean worldEnabledAtOpen;
    private final DifficultyPreset presetAtOpen;
    private final boolean insaneAtOpen;
    private final boolean buildAtPathAtOpen;
    private final boolean breakPathAtOpen;
    private final boolean alwaysArmoredAtOpen;
    private final boolean noBabiesAtOpen;
    private final List<? extends String> affectedAtOpen;
    private final int unseenMemoryAtOpen;
    private final int chunkCooldownAtOpen;
    private final int successCooldownAtOpen;
    private final int healthWeightAtOpen;
    private final int armorWeightAtOpen;

    public ZombieSenseConfigScreen(Screen parent) {
        super(parent, Minecraft.getInstance().options, TITLE);
        Minecraft minecraft = Minecraft.getInstance();
        this.inWorld = minecraft.level != null;
        // 存档级配置只在单人 / 局域网主机上由本进程的服务端持有，才能在这里改。
        this.editable = this.inWorld && minecraft.isLocalServer() && WorldConfig.SPEC.isLoaded();
        boolean loaded = this.inWorld && WorldConfig.SPEC.isLoaded();
        this.enabledAtOpen = SenseConfig.ENABLED.get();
        this.worldEnabledAtOpen = loaded && WorldConfig.WORLD_ENABLED.get();
        this.presetAtOpen = loaded ? WorldConfig.preset() : DifficultyPreset.CUSTOM;
        this.insaneAtOpen = loaded && WorldConfig.INSANE.get();
        this.buildAtPathAtOpen = loaded && WorldConfig.BUILD_PATH.get();
        this.breakPathAtOpen = loaded && WorldConfig.BREAK_PATH.get();
        this.alwaysArmoredAtOpen = loaded && WorldConfig.ALWAYS_ARMORED.get();
        this.noBabiesAtOpen = loaded && WorldConfig.NO_BABIES.get();
        this.affectedAtOpen = loaded ? List.copyOf(WorldConfig.AFFECTED_ZOMBIES.get()) : List.of();
        this.unseenMemoryAtOpen = loaded ? WorldConfig.UNSEEN_MEMORY_TICKS.get() : 200;
        this.chunkCooldownAtOpen = loaded ? WorldConfig.HEAVY_PATH_CHUNK_COOLDOWN_TICKS.get() : 10;
        this.successCooldownAtOpen = loaded ? WorldConfig.HEAVY_PATH_SUCCESS_COOLDOWN_TICKS.get() : 20;
        this.healthWeightAtOpen = loaded ? WorldConfig.HEAVY_PATH_HEALTH_WEIGHT.get() : 1;
        this.armorWeightAtOpen = loaded ? WorldConfig.HEAVY_PATH_ARMOR_WEIGHT.get() : 1;
    }

    // ------------------------------------------------------------------
    // 布局
    // ------------------------------------------------------------------

    /** 没有顶部大标题：标题放在侧栏左上角（主页没有侧栏，也不加标题）。 */
    @Override
    protected void addTitle() {
        this.layout.setHeaderHeight(0);
    }

    @Override
    protected void addContents() {
        if (this.inWorld) {
            LinearLayout sidebar = LinearLayout.vertical().spacing(ROW_SPACING);
            sidebar.addChild(new StringWidget(TITLE, this.font), settings -> settings.padding(0, 0, 0, 4).alignHorizontallyCenter());
            for (Category value : Category.values()) {
                boolean selected = value == this.category;
                Button button = Button.builder(value.label(), pressed -> switchCategory(value))
                        .width(SIDEBAR_WIDTH)
                        .build(HandCursorButton::new);
                // 选中的分类“被按掉”（置灰），与预设按钮同一套选中态写法。
                button.active = !selected;
                sidebar.addChild(button);
            }
            this.sidebar = sidebar;
            // 侧栏的子控件要能渲染和接收输入：逐个注册，位置在 repositionElements() 里统一摆。
            sidebar.visitChildren(child -> {
                if (child instanceof AbstractWidget widget) {
                    this.addRenderableWidget(widget);
                }
            });
        }
        // 列表不走 layout：repositionElements() 里自己摆到侧栏右侧，避免基类把它拉回全屏宽盖住侧栏。
        int listWidth = this.inWorld ? this.width - SIDEBAR_WIDTH - SIDEBAR_GAP - LIST_MARGIN * 2 : menuListWidth();
        this.configList = new ConfigList(this.minecraft, listWidth, this.layout.getContentHeight(), LIST_MARGIN);
        this.addRenderableWidget(this.configList);
        this.addOptions();
    }

    private int menuListWidth() {
        return Mth.clamp(this.width - 40, 200, 420);
    }

    /** 基类会把列表重设成 x=0、全屏宽并盖住侧栏；这里改为：侧栏留在 layout 里，列表摆到它右侧。 */
    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
        LinearLayout sidebar = this.sidebar;
        if (sidebar != null) {
            // 没有 header：侧栏从页顶留白处开始，与列表顶对齐。LinearLayout 以自身 getX/getY 为起点排子元素。
            sidebar.setPosition(LIST_MARGIN, LIST_MARGIN);
            sidebar.arrangeElements();
        }
        ConfigList list = this.configList;
        if (list != null) {
            int x = this.inWorld ? SIDEBAR_WIDTH + SIDEBAR_GAP + LIST_MARGIN : (this.width - menuListWidth()) / 2;
            int width = this.inWorld ? this.width - x - LIST_MARGIN : menuListWidth();
            list.updateSizeAndPosition(width, this.layout.getContentHeight() + this.layout.getHeaderHeight() - LIST_MARGIN * 2,
                    x, LIST_MARGIN);
        }
    }

    @Override
    protected void addOptions() {
        ConfigList list = this.configList;
        if (!this.inWorld) {
            list.addHeader(Component.translatable("zombiesense.config.header.enable"));
            list.addSmallRow(globalToggle());
            list.addHeader(Component.translatable("zombiesense.config.mainmenu.hint"));
            return;
        }
        if (!this.editable) {
            list.addHeader(Component.translatable("zombiesense.config.remote.hint"));
        }
        if (this.category == Category.BASIC) {
            list.addHeader(Component.translatable("zombiesense.config.header.enable"));
            list.addSmallRow(globalToggle(),
                    toggle("zombiesense.config.worldEnabled", WorldConfig.WORLD_ENABLED, "zombiesense.config.enabled.on", "zombiesense.config.enabled.off"));
            list.addHeader(Component.translatable("zombiesense.config.header.preset"));
            list.addPresetRow(WorldConfig.preset());
            return;
        }
        list.addHeader(Component.translatable("zombiesense.config.header.affected"));
        List<OptionInstance<Boolean>> affected = new ArrayList<>();
        for (String id : HordeZombies.VANILLA_ZOMBIE_TYPES) {
            String key = "zombiesense.config.zombie." + id.substring("minecraft:".length());
            affected.add(affectedToggle(key, id));
        }
        list.addSmallRow(affected.toArray(new OptionInstance<?>[0]));
        list.addSpacer();
        list.addHeader(Component.translatable("zombiesense.config.header.pathfinding"));
        list.addSmallRow(toggle("zombiesense.config.breakPath", WorldConfig.BREAK_PATH),
                toggle("zombiesense.config.buildPath", WorldConfig.BUILD_PATH));
        list.addHeader(Component.translatable("zombiesense.config.header.spawn"));
        list.addSmallRow(toggle("zombiesense.config.alwaysArmored", WorldConfig.ALWAYS_ARMORED),
                toggle("zombiesense.config.noBabies", WorldConfig.NO_BABIES));
        list.addSpacer();
        list.addHeader(Component.translatable("zombiesense.config.header.advanced"));
        list.addNumberRow("zombiesense.config.unseenMemoryTicks", WorldConfig.UNSEEN_MEMORY_TICKS, 20, 1200, "tick");
        list.addNumberRow("zombiesense.config.heavyPathChunkCooldownTicks",
                WorldConfig.HEAVY_PATH_CHUNK_COOLDOWN_TICKS, 0, 1200, "tick");
        list.addNumberRow("zombiesense.config.heavyPathSuccessCooldownTicks",
                WorldConfig.HEAVY_PATH_SUCCESS_COOLDOWN_TICKS, 0, 1200, "tick");
        list.addNumberRow("zombiesense.config.heavyPathHealthWeight", WorldConfig.HEAVY_PATH_HEALTH_WEIGHT, 0, 5, "");
        list.addNumberRow("zombiesense.config.heavyPathArmorWeight", WorldConfig.HEAVY_PATH_ARMOR_WEIGHT, 0, 5, "");
    }

    @Override
    protected void addFooter() {
        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(COLUMN_GAP));
        if (this.editable) {
            footer.addChild(Button.builder(Component.translatable("zombiesense.config.restore"), pressed -> restore())
                    .width(150).build());
        }
        footer.addChild(Button.builder(Component.translatable("zombiesense.config.close"), pressed -> discardAndClose())
                .width(120).build());
        if (this.editable || !this.inWorld) {
            footer.addChild(Button.builder(Component.translatable("zombiesense.config.saveAndClose"), pressed -> saveAndClose())
                    .width(150).build());
        }
    }

    // ------------------------------------------------------------------
    // 行控件
    // ------------------------------------------------------------------

    /** 全局开关：主页与局内都可改，文案“全局状态：启用 / 禁用”。 */
    private OptionInstance<Boolean> globalToggle() {
        return toggle("zombiesense.config.enabled", SenseConfig.ENABLED, "zombiesense.config.enabled.on", "zombiesense.config.enabled.off");
    }

    /** 开 / 关按钮，文案就是“名称：开 / 名称：关”，与原版视频设置一致。 */
    private OptionInstance<Boolean> toggle(String key, ModConfigSpec.BooleanValue value) {
        return toggle(key, value, "zombiesense.config.on", "zombiesense.config.off");
    }

    private OptionInstance<Boolean> toggle(String key, ModConfigSpec.BooleanValue value, String onKey, String offKey) {
        // 这里只返回“值”。26.3 的 CycleButton 默认按 NAME_AND_VALUE 把名称和值拼成“名称：值”，
        // 若再调用 Options.genericValueLabel(caption, …) 拼一遍名称，就会显示成“僵尸： 僵尸： 开”。
        // 与原生 BOOLEAN_TO_STRING 的写法一致（它只返回 OPTION_ON / OPTION_OFF）。
        return new OptionInstance<>(key, OptionInstance.noTooltip(),
                (caption, enabled) -> Component.translatable(Boolean.TRUE.equals(enabled) ? onKey : offKey),
                OptionInstance.BOOLEAN_VALUES, value.get(), enabled -> value.set(Boolean.TRUE.equals(enabled)));
    }

    /** “对哪些僵尸生效”：读写自定义存的列表，预设生效时也照常可改。 */
    private OptionInstance<Boolean> affectedToggle(String key, String typeId) {
        // 同上：只返回值，名称由 CycleButton 拼。
        return new OptionInstance<>(key, OptionInstance.noTooltip(),
                (caption, enabled) -> Component.translatable(Boolean.TRUE.equals(enabled) ? "zombiesense.config.on" : "zombiesense.config.off"),
                OptionInstance.BOOLEAN_VALUES, HordeZombies.isAffectedTypeId(typeId),
                enabled -> HordeZombies.setAffectedTypeId(typeId, Boolean.TRUE.equals(enabled)));
    }

    // ------------------------------------------------------------------
    // 页脚动作
    // ------------------------------------------------------------------

    private void switchCategory(Category next) {
        if (next == this.category) {
            return;
        }
        this.category = next;
        this.rebuild();
    }

    /** 丢弃当前列表与侧栏控件，重新走 init()。 */
    private void rebuild() {
        this.configList = null;
        this.sidebar = null;
        this.layout.removeChildren();
        this.rebuildWidgets();
    }

    private void restore() {
        if (!this.editable) {
            return;
        }
        WorldConfig.restoreDefaults();
        this.rebuild();
    }

    private void discardAndClose() {
        SenseConfig.ENABLED.set(this.enabledAtOpen);
        if (this.inWorld && WorldConfig.SPEC.isLoaded()) {
            WorldConfig.DIFFICULTY_PRESET.set(this.presetAtOpen);
            WorldConfig.WORLD_ENABLED.set(this.worldEnabledAtOpen);
            WorldConfig.INSANE.set(this.insaneAtOpen);
            WorldConfig.BUILD_PATH.set(this.buildAtPathAtOpen);
            WorldConfig.BREAK_PATH.set(this.breakPathAtOpen);
            WorldConfig.ALWAYS_ARMORED.set(this.alwaysArmoredAtOpen);
            WorldConfig.NO_BABIES.set(this.noBabiesAtOpen);
            WorldConfig.AFFECTED_ZOMBIES.set(this.affectedAtOpen);
            WorldConfig.UNSEEN_MEMORY_TICKS.set(this.unseenMemoryAtOpen);
            WorldConfig.HEAVY_PATH_CHUNK_COOLDOWN_TICKS.set(this.chunkCooldownAtOpen);
            WorldConfig.HEAVY_PATH_SUCCESS_COOLDOWN_TICKS.set(this.successCooldownAtOpen);
            WorldConfig.HEAVY_PATH_HEALTH_WEIGHT.set(this.healthWeightAtOpen);
            WorldConfig.HEAVY_PATH_ARMOR_WEIGHT.set(this.armorWeightAtOpen);
        }
        this.minecraft.gui.setScreen(this.lastScreen);
    }

    private void saveAndClose() {
        SenseConfig.SPEC.save();
        if (this.inWorld && WorldConfig.SPEC.isLoaded()) {
            WorldConfig.save();
        }
        this.minecraft.gui.setScreen(this.lastScreen);
    }

    /** ESC 与“关闭”同义：丢弃本次未保存的改动（基类默认会把滑条改动落地）。 */
    @Override
    public void onClose() {
        this.discardAndClose();
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    /**
     * 自绘定位的两列选项列表。行宽 = 列表宽 − 滚动条 − 两侧留白，两列各占一半；
     * 小标题用原版 {@link FocusableTextWidget}（居中、带下划线）。
     */
    private final class ConfigList extends ContainerObjectSelectionList<ConfigList.Row> {

        private ConfigList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, ROW_HEIGHT + ROW_SPACING);
            this.centerListVertically = false;
        }

        @Override
        public int getRowWidth() {
            return Math.max(100, this.getWidth() - ROW_INNER_PADDING * 2 - this.scrollbarWidth() - SCROLLBAR_RESERVE);
        }

        /** 原版 OptionsList.addHeader 同款间距：非首个标题上方留两行高。 */
        void addHeader(Component text) {
            int paddingTop = this.children().isEmpty() ? 0 : HEADER_PADDING;
            HeaderRow row = new HeaderRow(text, paddingTop);
            this.addEntry(row, paddingTop + HEADER_HEIGHT + HEADER_PADDING);
        }

        void addSpacer() {
            this.addEntry(new SpacerRow(), SPACER_HEIGHT);
        }

        /** 一行最多两个控件（开关或滑条），文案自带名称。 */
        @SafeVarargs
        final void addSmallRow(OptionInstance<?>... options) {
            for (int i = 0; i < options.length; i += 2) {
                List<AbstractWidget> widgets = new ArrayList<>(2);
                widgets.add(lockable(options[i].createButton(ZombieSenseConfigScreen.this.options)));
                if (i < options.length - 1) {
                    widgets.add(lockable(options[i + 1].createButton(ZombieSenseConfigScreen.this.options)));
                }
                this.addEntry(new WidgetRow(widgets));
            }
        }

        /** 一个数字输入框占满整行：左侧名称，右侧输入框（再右是单位）。 */
        void addNumberRow(String key, ModConfigSpec.IntValue value, int min, int max, String unit) {
            Component name = Component.translatable(key);
            Font font = ZombieSenseConfigScreen.this.font;
            NumberField field = new NumberField(font, FIELD_WIDTH, ROW_HEIGHT, name, value, min, max);
            if (ZombieSenseConfigScreen.this.inWorld && !ZombieSenseConfigScreen.this.editable) {
                field.lock();
            }
            List<AbstractWidget> widgets = new ArrayList<>(3);
            widgets.add(new StringWidget(name, font));
            widgets.add(field);
            if (!unit.isEmpty()) {
                widgets.add(new StringWidget(Component.literal(unit), font));
            }
            this.addEntry(new NumberRow(widgets, unit.isEmpty() ? 0 : font.width(unit)));
        }

        /** 难度预设：一行【标准】【彻底疯狂（地狱岩）】，下一行【自定义】；三选一互斥，选中的“被按掉”。 */
        void addPresetRow(DifficultyPreset selected) {
            this.addEntry(new WidgetRow(List.of(
                    presetButton(DifficultyPreset.STANDARD, selected),
                    presetButton(DifficultyPreset.INSANE, selected))));
            this.addEntry(new WidgetRow(List.of(presetButton(DifficultyPreset.CUSTOM, selected))));
        }

        private Button presetButton(DifficultyPreset target, DifficultyPreset selected) {
            Component label = Component.translatable("zombiesense.config.preset." + target.name().toLowerCase(Locale.ROOT));
            String tooltipKey = "zombiesense.config.preset.tooltip." + target.name().toLowerCase(Locale.ROOT);
            Button button = (target == DifficultyPreset.INSANE)
                    ? new NetherrackButton(Button.builder(label, pressed -> selectPreset(target))
                            .tooltip(Tooltip.create(Component.translatable(tooltipKey))))
                    : Button.builder(label, pressed -> selectPreset(target))
                            .tooltip(Tooltip.create(Component.translatable(tooltipKey)))
                            .build(HandCursorButton::new);
            // 选中项“被按掉”（置灰不可点）；远程只读时全部不可点。
            button.active = editable && target != selected;
            return button;
        }

        private void selectPreset(DifficultyPreset target) {
            if (!ZombieSenseConfigScreen.this.editable) {
                return;
            }
            WorldConfig.DIFFICULTY_PRESET.set(target);
            // 重建以刷新“被按掉”的状态。
            ZombieSenseConfigScreen.this.rebuild();
        }

        private <W extends AbstractWidget> W lockable(W widget) {
            if (ZombieSenseConfigScreen.this.inWorld && !ZombieSenseConfigScreen.this.editable) {
                widget.active = false;
            }
            return widget;
        }

        /** 两列各占行宽一半，按列表区域定位。 */
        private void placeWidgets(List<AbstractWidget> widgets, int y) {
            // 控件排在“行宽去掉两侧留白”的可用区域内；不能从 rowLeft + 留白 起却按整行宽算列宽，
            // 那样右列会伸出 getRowRight()，被滚动条压住（beta.2 截图里右列被裁的原因）。
            int contentLeft = this.getRowLeft() + ROW_INNER_PADDING;
            int usableWidth = this.getRowWidth() - ROW_INNER_PADDING * 2;
            int columns = Math.max(1, widgets.size());
            int columnWidth = (usableWidth - COLUMN_GAP * (columns - 1)) / columns;
            for (int i = 0; i < widgets.size(); i++) {
                AbstractWidget widget = widgets.get(i);
                widget.setWidth(columnWidth);
                widget.setHeight(ROW_HEIGHT);
                widget.setPosition(contentLeft + i * (columnWidth + COLUMN_GAP), y);
            }
        }

        /** 名称靠左垂直居中；输入框靠右（再右是单位）。 */
        private void placeNumberRow(List<AbstractWidget> widgets, int unitWidth, int y) {
            int contentLeft = this.getRowLeft() + ROW_INNER_PADDING;
            int contentRight = this.getRowLeft() + this.getRowWidth() - ROW_INNER_PADDING;
            int fieldRight = contentRight - unitWidth - (unitWidth > 0 ? FIELD_GAP : 0);
            AbstractWidget field = widgets.get(1);
            field.setWidth(FIELD_WIDTH);
            field.setHeight(ROW_HEIGHT);
            field.setPosition(fieldRight - FIELD_WIDTH, y);
            if (widgets.size() > 2) {
                AbstractWidget unit = widgets.get(2);
                unit.setWidth(unitWidth);
                unit.setHeight(ROW_HEIGHT);
                unit.setPosition(contentRight - unitWidth, y);
            }
            AbstractWidget name = widgets.get(0);
            name.setHeight(ROW_HEIGHT);
            name.setPosition(contentLeft, y);
            // StringWidget 从自身 getX() 起左对齐、按高度垂直居中；名称过长时截断，不压到输入框。
            ((StringWidget) name).setMaxWidth(Math.max(20, field.getX() - FIELD_GAP - contentLeft));
        }

        abstract class Row extends ContainerObjectSelectionList.Entry<Row> {
            abstract List<AbstractWidget> widgets();

            @Override
            public List<? extends GuiEventListener> children() {
                return this.widgets();
            }

            @Override
            public List<? extends NarratableEntry> narratables() {
                return this.widgets();
            }
        }

        final class WidgetRow extends Row {
            private final List<AbstractWidget> widgets;

            WidgetRow(List<AbstractWidget> widgets) {
                this.widgets = widgets;
            }

            @Override
            List<AbstractWidget> widgets() {
                return this.widgets;
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                placeWidgets(this.widgets, this.getContentY());
                for (AbstractWidget widget : this.widgets) {
                    widget.extractRenderState(graphics, mouseX, mouseY, a);
                }
            }
        }

        final class HeaderRow extends Row {
            private final FocusableTextWidget widget;
            private final int paddingTop;

            HeaderRow(Component text, int paddingTop) {
                this.widget = FocusableTextWidget.builder(text, ZombieSenseConfigScreen.this.font)
                        .alwaysShowBorder(false)
                        .backgroundFill(FocusableTextWidget.BackgroundFill.ON_FOCUS)
                        .build();
                this.paddingTop = paddingTop;
            }

            @Override
            List<AbstractWidget> widgets() {
                return List.of(this.widget);
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                this.widget.setPosition(ConfigList.this.getRowLeft() + (ConfigList.this.getRowWidth() - this.widget.getWidth()) / 2,
                        this.getContentY() + this.paddingTop);
                this.widget.extractRenderState(graphics, mouseX, mouseY, a);
            }
        }

        /** 数字行：名称（不可聚焦）+ 输入框（可聚焦）+ 单位。 */
        final class NumberRow extends Row {
            private final List<AbstractWidget> widgets;
            private final int unitWidth;

            NumberRow(List<AbstractWidget> widgets, int unitWidth) {
                this.widgets = widgets;
                this.unitWidth = unitWidth;
            }

            @Override
            List<AbstractWidget> widgets() {
                return this.widgets;
            }

            /** 只有输入框参与聚焦 / 朗读；名称和单位只是文字。 */
            @Override
            public List<? extends GuiEventListener> children() {
                return List.of(this.widgets.get(1));
            }

            @Override
            public List<? extends NarratableEntry> narratables() {
                return List.of(this.widgets.get(1));
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                placeNumberRow(this.widgets, this.unitWidth, this.getContentY());
                for (AbstractWidget widget : this.widgets) {
                    widget.extractRenderState(graphics, mouseX, mouseY, a);
                }
            }
        }

        final class SpacerRow extends Row {
            @Override
            List<AbstractWidget> widgets() {
                return List.of();
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
            }
        }
    }

    // ------------------------------------------------------------------
    // 自定义控件
    // ------------------------------------------------------------------

    /**
     * 选中态仍是 inactive（置灰、“被按掉”），但原版 {@link AbstractWidget#handleCursor} 对“悬停且 inactive”会请求
     * 禁止符号。这里改为：只要悬停就是小手。
     */
    private static final class HandCursorButton extends Button {

        HandCursorButton(Builder builder) {
            super(builder);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
            // 与 Button.Plain 相同的外观；只改光标。
            this.extractDefaultSprite(graphics);
            this.extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
        }

        @Override
        protected void handleCursor(GuiGraphicsExtractor graphics) {
            if (this.isHovered()) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
        }
    }

    /**
     * “彻底疯狂”：用方块图集里的地狱岩贴图 16×16 平铺当按钮底，边缘画法与原版石头按钮
     * （{@code widget/button.png} 系列九宫格贴图）逐像素对齐：
     * <ul>
     *   <li>外轮廓 1px：普通 / 选中黑色，悬停白色（原版 {@code button_highlighted} 的那一圈白边）；</li>
     *   <li>高光：上 1px + 左 1px；阴影：下 2px + 右 1px——这就是原版“像按钮”的立体感；</li>
     *   <li>悬停时内部只提亮约 4%（原版 {@code 6F6F6F -> 757575}），不整体泛白；</li>
     *   <li>选中（inactive）同原版 disabled：压暗、黑轮廓、无斜面。</li>
     * </ul>
     * 叠加色按原版贴图的比例从地狱岩平均色（{@code 622626}）推导：高光 = 内部 × 1.53（{@code AAAA/6F6F}），
     * 阴影 = 内部 × 0.78（{@code 5656/6F6F}，这里略加强到 0.72 以盖住石头噪点）。半透明叠加可保留石头纹理。
     */
    private final class NetherrackButton extends Button {

        private static final Identifier NETHERRACK = Identifier.withDefaultNamespace("block/netherrack");
        private static final int TILE = 16;
        private static final int OUTLINE = 0xFF000000;
        private static final int OUTLINE_HOVERED = 0xFFFFFFFF;
        private static final int HIGHLIGHT = 0xA0B44646;
        private static final int SHADOW = 0x48000000;
        private static final int HOVER_OVERLAY = 0x0CFFFFFF;
        private static final int SELECTED_OVERLAY = 0x80000000;

        NetherrackButton(Builder builder) {
            super(builder);
        }

        @Override
        protected void handleCursor(GuiGraphicsExtractor graphics) {
            if (this.isHovered()) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
            if (!this.extractNetherrack(graphics)) {
                // 图集 / 贴图拿不到时退回原版按钮外观；配置页绝不能把游戏弄崩。
                this.extractDefaultSprite(graphics);
            }
            this.extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
        }

        /**
         * @return 画成功了 true；图集或贴图不可用则 false（调用方退回原版外观）。
         *
         * <p>必须走原版同款的 {@code blitSprite(pipeline, sprite, x, y, w, h)}（按 {@code atlasLocation} 从 TextureManager
         * 取贴图）。beta.7 曾直接调 {@code blit(GpuTextureView, GpuSampler, …)} 塞方块图集的视图，游戏里画出来的是整张图集的
         * 拉伸碎片并盖住列表顶部。边缘不足 16px 的部分用 scissor 裁掉，不手动裁 UV。</p>
         */
        private boolean extractNetherrack(GuiGraphicsExtractor graphics) {
            int x = this.getX();
            int y = this.getY();
            int width = this.getWidth();
            int height = this.getHeight();
            // 方块图集在资源加载时就已拼接；每帧取一次（两次查表），资源重载后自然跟随。
            // 注意 AtlasManager 按“图集 id”（AtlasIds.BLOCKS，即 atlases/blocks.json）索引，
            // 不是 TextureAtlas.LOCATION_BLOCKS 那个贴图路径——用错会抛 “Invalid atlas id”。
            TextureAtlas atlas;
            TextureAtlasSprite sprite;
            try {
                atlas = ZombieSenseConfigScreen.this.minecraft.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
                sprite = atlas.getSprite(NETHERRACK);
                if (sprite == null || sprite == atlas.missingSprite()) {
                    return false;
                }
            } catch (RuntimeException e) {
                return false;
            }
            graphics.enableScissor(x, y, x + width, y + height);
            for (int ty = 0; ty < height; ty += TILE) {
                for (int tx = 0; tx < width; tx += TILE) {
                    graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x + tx, y + ty, TILE, TILE);
                }
            }
            graphics.disableScissor();
            boolean hovered = this.isActive() && this.isHovered();
            if (!this.isActive()) {
                // 选中项 = 原版 disabled：压暗、无斜面。
                graphics.fill(x, y, x + width, y + height, SELECTED_OVERLAY);
            } else if (width >= 8 && height >= 8) {
                // 斜面几何照抄原版 200×20 贴图：高光 (x+1..x+w-3, y+1) 与 (x+1, y+1..y+h-4)，
                // 阴影 (x+2..x+w-2, y+h-3..y+h-2) 与 (x+w-2, y+2..y+h-2)；角落处高光不压阴影。
                graphics.fill(x + 1, y + 1, x + width - 2, y + 2, HIGHLIGHT);
                graphics.fill(x + 1, y + 1, x + 2, y + height - 3, HIGHLIGHT);
                graphics.fill(x + 2, y + height - 3, x + width - 1, y + height - 1, SHADOW);
                graphics.fill(x + width - 2, y + 2, x + width - 1, y + height - 1, SHADOW);
                if (hovered) {
                    graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, HOVER_OVERLAY);
                }
            }
            int outline = hovered ? OUTLINE_HOVERED : OUTLINE;
            graphics.fill(x, y, x + width, y + 1, outline);
            graphics.fill(x, y + height - 1, x + width, y + height, outline);
            graphics.fill(x, y, x + 1, y + height, outline);
            graphics.fill(x + width - 1, y, x + width, y + height, outline);
            return true;
        }
    }

    /** 数字输入框：只接受范围内的非负整数；失焦时把文本写回当前值；远程只读时不可编辑。 */
    private final class NumberField extends EditBox {

        private final ModConfigSpec.IntValue value;
        private final int min;
        private final int max;
        private boolean locked;

        NumberField(Font font, int width, int height, Component name, ModConfigSpec.IntValue value, int min, int max) {
            super(font, 0, 0, width, height, name);
            this.value = value;
            this.min = min;
            this.max = max;
            this.setMaxLength(4);
            this.setCanLoseFocus(true);
            this.setValue(String.valueOf(value.get()));
            this.setResponder(text -> {
                if (this.locked || text.isEmpty() || text.length() > 4) {
                    return;
                }
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c < '0' || c > '9') {
                        return;
                    }
                }
                int parsed = Integer.parseInt(text);
                if (parsed >= min && parsed <= max) {
                    value.set(parsed);
                }
            });
        }

        /** 远程只读：不可编辑，且不响应输入。 */
        void lock() {
            this.locked = true;
            this.setEditable(false);
        }

        @Override
        public void setFocused(boolean focused) {
            super.setFocused(focused);
            if (!focused && !this.locked) {
                // 输到一半（空 / 越界 / 非数字）时放弃文本，显示实际生效的值。
                this.setValue(String.valueOf(this.value.get()));
            }
        }
    }
}
