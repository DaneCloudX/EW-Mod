package com.ew.ew.client;

import com.ew.ew.EWMod;
import com.ew.ew.net.Engrave;
import com.ew.ew.spell.*;
import com.ew.ew.spell.SpellDef.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid="ew", value=Dist.CLIENT)
public class RuneTableScreen extends Screen {
    @SubscribeEvent
    public static void use(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide() && !e.getEntity().isShiftKeyDown()
                && e.getLevel().getBlockState(e.getPos()).is(EWMod.TABLE.get())) {
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            Minecraft.getInstance().setScreen(new RuneTableScreen(e.getPos().immutable()));
        }
    }

    private final BlockPos pos;
    private final String[] slots = {"","","","",""};
    private final String[] labels = {"元素","形态","修正 I","修正 II","修正 III"};
    private EditBox name;
    private ChromeButton craft;
    private int x,y;

    private RuneTableScreen(BlockPos pos) {
        super(Component.translatable("block.ew.rune_table"));
        this.pos = pos;
    }

    private List<String> choices(int i) {
        Enum<?>[] all = i==0 ? Element.values() : i==1 ? Form.values() : Modifier.values();
        var options = new ArrayList<String>();
        for (var rune : all) {
            var item = EWMod.RUNES.get(Inscription.key(rune.name()));
            if (item != null && (i!=4 || quality(rune.name())>=2) && !Engrave.find(minecraft.player,item.get()).isEmpty()) options.add(rune.name());
        }
        if (i>=2 || options.isEmpty()) options.add("");
        return options;
    }

    private int quality(String rune) {
        return Engrave.grade(Engrave.find(minecraft.player,EWMod.RUNES.get(Inscription.key(rune)).get()));
    }

    private int grade() {
        return Arrays.stream(slots).filter(s->!s.isEmpty()).mapToInt(this::quality).min().orElse(0);
    }

    private Component label(int i) {
        if (slots[i].isEmpty()) return Component.literal(i<2 ? "缺少符文" : "＋ 可选");
        return Component.translatable("item.ew."+Inscription.key(slots[i])).append(" · "+Progression.QUALITY[quality(slots[i])]);
    }

    private String code() {
        return String.join(",", Arrays.stream(slots).filter(s -> !s.isEmpty()).toList());
    }

    private String error() {
        var def = Inscription.parse(code());
        if (def==null) return "请携带元素与形态符文";
        if (!slots[4].isEmpty() && grade()<2) return "第三槽需要所有符文达到罕见品质";
        if (new HashSet<>(def.modifiers()).size()!=def.modifiers().size()) return "修正符文不能重复";
        for (var m : def.modifiers()) {
            if (!SpellRules.compatible(def,m)) return Component.translatable("item.ew."+Inscription.key(m.name())).getString()+" 与当前构式不兼容";
        }
        if (SpellRules.error(def)!=null) return SpellRules.error(def);
        if (Engrave.find(minecraft.player,Items.PAPER).isEmpty()) return "缺少纸 × 1";
        if (name.getValue().isBlank()) return "请填写卷轴名称";
        return null;
    }

    protected void init() {
        x=(width-304)/2; y=(height-232)/2;
        for(int i=0;i<5;i++) {
            int slot=i;
            if(i<2 && slots[i].isEmpty()) slots[i]=choices(i).getFirst();
            var choice=addRenderableWidget(new ChromeButton(x+14+i%2*142,y+38+i/2*36,134,20,label(i), b -> {
                var options=choices(slot);
                slots[slot]=options.get((options.indexOf(slots[slot])+1)%options.size());
                b.setMessage(label(slot));
                if (grade()<2 && slot!=4) slots[4]="";
                rebuildWidgets();
            },null));
            if(i==4 && grade()<2) {
                choice.active=false;
                choice.setMessage(Component.literal("紫阶解锁"));
            }
        }
        String old=name==null ? "" : name.getValue();
        name=addRenderableWidget(new EditBox(font,x+15,y+150,273,18,Component.literal("卷轴名称")));
        name.setMaxLength(24);
        name.setValue(old);
        name.setHint(Component.literal("输入卷轴名称"));
        craft=addRenderableWidget(new ChromeButton(x+14,y+198,276,20,Component.literal("刻印卷轴  ·  消耗纸 × 1 和所选符文"),b->{
            if(error()==null) {
                ClientPacketDistributor.sendToServer(new Engrave(pos,code(),name.getValue().strip(),grade()));
                onClose();
            }
        },null));
        name.setResponder(v->craft.active=error()==null);
        craft.active=error()==null;
    }

    public boolean isPauseScreen() { return false; }
    public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        HudKit.panel(g,x,y,304,232,6);
        HudKit.textCenter(g,font,title,x+152,y+12,0xffffda90);
        for(int i=0;i<5;i++) g.text(font,Component.literal(labels[i]),x+16+i%2*142,y+26+i/2*36,0xffc3b7dd,false);
        g.text(font,Component.literal("优先选最高品质 · 最低品质决定上限"),x+16,y+136,0xffcebd9a,false);
        craft.active=error()==null;
        var def=Inscription.parse(code());
        String issue=error();
        if(def!=null && SpellRules.error(def)==null)
            HudKit.textCenter(g,font,Component.literal(Engrave.preview(def,grade())),x+224,y+116,0xff8adfff);
        HudKit.textCenter(g,font,Component.literal(issue==null?"构式有效":issue),x+152,y+177,issue==null?0xff83edbb:0xffffa38d);
        super.extractRenderState(g,mx,my,dt);
    }
}
