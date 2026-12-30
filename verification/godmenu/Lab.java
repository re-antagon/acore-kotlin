import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.data.registries.VanillaRegistries;
import java.util.*;
import org.antagon.acore.feature.godmenu.AltarGrid;
import org.bukkit.craftbukkit.inventory.*;
import java.lang.reflect.Proxy;
import java.io.*;
public class Lab {
 static class View extends CraftInventoryView<ChestMenu,CraftInventory>{
  View(ChestMenu m){super(null,null,m);}
  public int convertSlot(int i){return i;}
  public void setItem(int i,org.bukkit.inventory.ItemStack s){container.getSlot(i).set(CraftItemStack.asNMSCopy(s));}
 }
 static boolean cancel;
 static void drag(ChestMenu m, ServerPlayer p,int type){
  m.clicked(-999,type*4,ContainerInput.QUICK_CRAFT,p);
  for(int s:new int[]{4,5,12})m.clicked(s,type*4+1,ContainerInput.QUICK_CRAFT,p);
  m.clicked(-999,type*4+2,ContainerInput.QUICK_CRAFT,p);
 }
 static Set<Integer> grid = Set.of(3,4,5,12,13,14,21,22,23);
 public static void main(String[] args) throws Exception {
 try(var log=new PrintStream("probe.txt")){
 try {
 SharedConstants.tryDetectVersion();
 Bootstrap.bootStrap();
 org.bukkit.craftbukkit.CraftRegistry.setMinecraftRegistry(net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
 var lookup=VanillaRegistries.createWorldLookup();
 for(var group: BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup))
    group.forEach((holder,components)->holder.bindComponents(components));
 log.println(new ItemStack(Items.DIAMOND, 64));
 var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
 field.setAccessible(true);
 var player=(ServerPlayer)((sun.misc.Unsafe)field.get(null)).allocateInstance(ServerPlayer.class);
 var inv=new Inventory(player,new EntityEquipment());
 var f=Player.class.getDeclaredField("inventory");f.setAccessible(true);f.set(player,inv);
 var m=ChestMenu.fiveRows(1,inv);
 player.containerMenu=m;
 for(int i=0;i<45;i++) if(!grid.contains(i)){
 var fill=CraftItemStack.asBukkitMirror(new ItemStack(Items.PAPER, 8));
 org.antagon.acore.util.ConfigItemKt.preventSlotMerging(fill);
 if(fill.getAmount()!=1 || fill.getMaxStackSize()!=1)throw new AssertionError("slot protection");
 m.getSlot(i).set(CraftItemStack.asNMSCopy(fill));}
 log.println("shared slot protection PASS");
 for(int i=0;i<10;i++)m.getSlot(45+i).set(new ItemStack(Items.DIAMOND,64));
 for(int i=0;i<10;i++)m.quickMoveStack(player,45+i);
 check(m,640,576);log.println("shift in + full PASS");
 for(int i:grid)m.quickMoveStack(player,i);
 check(m,640,0);log.println("shift out PASS");
 m.getSlot(3).set(new ItemStack(Items.DIAMOND,13));
 m.clicked(3,1,ContainerInput.SWAP,player);
 check(m,653,64);log.println("hotbar PASS");
 m.setCarried(new ItemStack(Items.DIAMOND,1));
 m.clicked(4,0,ContainerInput.PICKUP_ALL,player);
 check(m,654,-1);log.println("double-click "+m.getCarried());
 if(m.getCarried().getCount()!=64)throw new AssertionError();
 var unsafe=(sun.misc.Unsafe)field.get(null);
 var view=(View)unsafe.allocateInstance(View.class);
 f=CraftInventoryView.class.getDeclaredField("container");f.setAccessible(true);f.set(view,m);
 f=ChestMenu.class.getDeclaredField("view");f.setAccessible(true);f.set(m,view);
 var cl=Lab.class.getClassLoader();
 var pm=Proxy.newProxyInstance(cl,new Class[]{org.bukkit.plugin.PluginManager.class},(x,method,a)->{
 if(method.getName().equals("callEvent") && a[0] instanceof org.bukkit.event.inventory.InventoryDragEvent ev)
    ev.setCancelled(cancel || ev.getRawSlots().stream().anyMatch(AltarGrid.Companion::isProtected));
 return null;});
 var fake=Proxy.newProxyInstance(cl,new Class[]{org.bukkit.Server.class},(x,method,a)->method.getName().equals("getPluginManager")?pm:null);
 f=org.bukkit.Bukkit.class.getDeclaredField("server");f.setAccessible(true);f.set(null,fake);
 cancel=true;drag(m,player,0);check(m,654,-1);
 if(m.getCarried().getCount()!=64)throw new AssertionError("cancel");
 log.println("cancel drag PASS");
 cancel=false;drag(m,player,0);check(m,654,-1);
 if(m.getCarried().getCount()!=1)throw new AssertionError("drag");
 log.println("drag PASS");
 var top=new CraftInventory(m.getContainer());
 var test=new AltarGrid<org.bukkit.inventory.ItemStack>(top::getItem,org.bukkit.inventory.ItemStack::clone,i->{top.clear(i);return kotlin.Unit.INSTANCE;});
 var returned=test.close();
 int count=returned.stream().mapToInt(org.bukkit.inventory.ItemStack::getAmount).sum();
 if(count<63||!test.close().isEmpty())throw new AssertionError();
 check(m,654-count,0);log.println("real grid close twice PASS "+count);
 for(int capacity:new int[]{0,1,18,64,77,128}){
   var dest=new CraftInventory(new net.minecraft.world.SimpleContainer(2));
   int left=128-capacity;
   for(int i=0;i<2 && left>0;i++){
      dest.setItem(i,CraftItemStack.asBukkitCopy(new ItemStack(Items.DIAMOND,Math.min(left,64))));
      left-=Math.min(left,64);
   }
   var input=returned.stream().map(org.bukkit.inventory.ItemStack::clone).toArray(org.bukkit.inventory.ItemStack[]::new);
   var extra=dest.addItem(input);
   int rest=extra.values().stream().mapToInt(org.bukkit.inventory.ItemStack::getAmount).sum();
   int after=Arrays.stream(dest.getContents()).filter(Objects::nonNull).mapToInt(org.bukkit.inventory.ItemStack::getAmount).sum();
   if(after+rest!=128-capacity+count || rest!=Math.max(0,count-capacity))throw new AssertionError("overflow "+capacity);
 }
 log.println("6 return capacities PASS");
 for(int mode=0;mode<4;mode++){
    final int path=mode;
    m.getSlot(3).set(new ItemStack(Items.DIAMOND,31));
    var batch=new AltarGrid<org.bukkit.inventory.ItemStack>(top::getItem,org.bukkit.inventory.ItemStack::clone,i->{top.clear(i);return kotlin.Unit.INSTANCE;});
    int[] paid={0}, back={0};
    Runnable close=()->back[0]+=batch.close().stream().mapToInt(org.bukkit.inventory.ItemStack::getAmount).sum();
    Runnable submit=()->batch.consume(items->{
      if(path==1)close.run();
      if(path==2)top.getItem(3).setAmount(30);
      return items.stream().mapToInt(org.bukkit.inventory.ItemStack::getAmount).sum();
    },n->{paid[0]+=n;if(path==3)close.run();return kotlin.Unit.INSTANCE;});
    submit.run(); if(path!=2)submit.run();close.run();close.run();
    if(paid[0]!=(path==0||path==3?31:0)||back[0]!=(path==1?31:path==2?30:0))throw new AssertionError("path "+path);
 }
 log.println("real grid confirm/close/mutation PASS");
 }catch(Throwable e){e.printStackTrace(log);throw e;}
 }}
 static void check(ChestMenu m,int expected,int top){
 int total=m.getCarried().getCount(),upper=0;
 for(int i=0;i<81;i++){
 var s=m.getSlot(i).getItem();
 if(i<45&&!grid.contains(i)){if(!s.is(Items.PAPER)||s.getCount()!=1)throw new AssertionError(i);continue;}
 if(!s.isEmpty()&&!s.is(Items.DIAMOND))throw new AssertionError(i);
 total+=s.getCount();if(i<45)upper+=s.getCount();}
 if(total!=expected||top>=0&&upper!=top)throw new AssertionError(total+" upper "+upper);
 }
}
