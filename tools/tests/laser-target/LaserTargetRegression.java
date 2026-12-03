package rearth.oritech.regression;
import com.google.gson.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.common.Mod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import rearth.oritech.block.entity.interaction.EndericLaserBlockEntity;
import rearth.oritech.init.BlockContent;
import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;

@Mod(value="oritech_laser_regression",dist=Dist.DEDICATED_SERVER)
public final class LaserTargetRegression {
 public LaserTargetRegression(){NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e)->e.getDispatcher().register(Commands.literal("lasertargetregression").requires(c->c.getEntity()==null).executes(c->run(c.getSource().getServer()))));}
 static final JsonArray checks=new JsonArray();
 static void check(boolean b,String name){if(!b)throw new AssertionError(name);checks.add(name);}
 static Field field(String name)throws Exception{Field f=EndericLaserBlockEntity.class.getDeclaredField(name);f.setAccessible(true);return f;}
 static void put(EndericLaserBlockEntity e,String name,Object value)throws Exception{field(name).set(e,value);}
 static Object get(EndericLaserBlockEntity e,String name)throws Exception{return field(name).get(e);}
 static void scan(EndericLaserBlockEntity e)throws Exception{Method m=EndericLaserBlockEntity.class.getDeclaredMethod("findNextBlockBreakTarget");m.setAccessible(true);try{m.invoke(e);}catch(InvocationTargetException x){throw (Exception)x.getCause();}}
 static EndericLaserBlockEntity laser(ServerLevel level,int x){
  BlockPos pos=new BlockPos(x,100,0);level.setBlock(pos,BlockContent.ENDERIC_LASER.get().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.UP).setValue(BlockStateProperties.ATTACHED,true),3);
  return (EndericLaserBlockEntity)level.getBlockEntity(pos);
 }
 static EndericLaserBlockEntity create(ServerLevel l,int x){BlockPos p=new BlockPos(x,100,0);var e=new EndericLaserBlockEntity(p,BlockContent.ENDERIC_LASER.get().defaultBlockState());e.setLevel(l);return e;}
 int run(MinecraftServer server){JsonObject out=new JsonObject();out.add("checks",checks);boolean fixed=Boolean.getBoolean("oritech.laser.fixed");
 try{
  check(Boolean.getBoolean("oritech.laser.fixture")&&server.getLocalIp().equals("127.0.0.1")&&server.getPlayerCount()==0,"private-loopback-no-real-players");ServerLevel l=server.overworld();
  var broken=create(l,0);BlockPos block=new BlockPos(5,100,0);l.setBlock(block,Blocks.STONE.defaultBlockState(),3);put(broken,"currentTarget",block);put(broken,"targetDirection",null);
  Throwable failure=null;try{broken.finishBlockBreaking(block,Blocks.STONE.defaultBlockState());}catch(Throwable t){failure=t;}
  check(l.getBlockState(block).isAir(),"actual-block-break-completed");
  if(!fixed){check(failure instanceof NullPointerException&&failure.getStackTrace()[0].getMethodName().equals("findNextBlockBreakTarget"),"baseline-reproduces-exact-post-break-null-direction-crash");out.addProperty("phase","passed");}
  else{
   check(failure==null,"post-break-null-direction-does-not-crash");check(BlockPos.ZERO.equals(get(broken,"currentTarget")),"missing-direction-becomes-idle");
   check(broken.inventory.getItem(0).getCount()==1,"actual-break-drops-collected-once");
   var unset=create(l,20);put(unset,"targetDirection",BlockPos.ZERO);put(unset,"currentTarget",new BlockPos(25,100,0));scan(unset);check(BlockPos.ZERO.equals(get(unset,"currentTarget")),"zero-sentinel-does-not-scan-world-origin");
   check(!unset.setTargetFromDesignator(new BlockPos(25,100,0)),"invalid-designator-on-fresh-laser-safe");
   var area=create(l,40);BlockPos next=new BlockPos(45,100,0);l.setBlock(next,Blocks.STONE.defaultBlockState(),3);put(area,"targetDirection",null);put(area,"pendingArea",new ArrayDeque<>(List.of(next)));scan(area);check(next.equals(get(area,"currentTarget")),"queued-area-target-preserved-before-direction-check");area.finishBlockBreaking(next,Blocks.STONE.defaultBlockState());check(BlockPos.ZERO.equals(get(area,"currentTarget")),"exhausted-area-without-direction-safe");
   var normal=create(l,80);BlockPos head=normal.getLaserHeadPosition();BlockPos first=head.offset(5,0,0),second=head.offset(7,0,0);l.setBlock(first,Blocks.STONE.defaultBlockState(),3);l.setBlock(second,Blocks.STONE.defaultBlockState(),3);
   check(normal.setTargetFromDesignator(first),"valid-designator-accepted");check(first.equals(get(normal,"currentTarget")),"normal-raycast-selects-first-block");normal.finishBlockBreaking(first,Blocks.STONE.defaultBlockState());check(second.equals(get(normal,"currentTarget")),"normal-mining-continues-to-next-block");check(first.equals(get(normal,"targetDirection")),"configured-direction-preserved");normal.finishBlockBreaking(second,Blocks.STONE.defaultBlockState());check(BlockPos.ZERO.equals(get(normal,"currentTarget")),"normal-exhausted-ray-idles");check(normal.inventory.getItem(0).getCount()==2,"normal-mining-drops-exactly-two");
   put(normal,"targetDirection",null);var before=normal.inventory.getItem(0).copy();for(int i=0;i<100;i++)scan(normal);check(normal.inventory.getItem(0).getCount()==before.getCount(),"repeated-idle-scans-no-duplicate-drops");
   var ticked=create(l,120);BlockPos tickBlock=new BlockPos(125,100,0);l.setBlock(tickBlock,Blocks.STONE.defaultBlockState(),3);put(ticked,"currentTarget",tickBlock);put(ticked,"targetDirection",null);put(ticked,"progress",ticked.getTargetBlockEnergyNeeded());ticked.getEnergyStorageForMultiblock(null).energy=20000;
   long energy=ticked.getEnergyStorageForMultiblock(null).energy;var active=ticked.getBlockState().setValue(rearth.oritech.block.base.block.MultiblockMachine.ASSEMBLED,true);ticked.serverTick(l,ticked.getBlockPos(),active,ticked);
   check(l.getBlockState(tickBlock).isAir()&&BlockPos.ZERO.equals(get(ticked,"currentTarget")),"actual-server-tick-break-path-no-crash");check(ticked.getEnergyStorageForMultiblock(null).energy==energy-ticked.energyRequiredToFire(),"tick-energy-charged-once");
   UUID owner=UUID.fromString("00000000-0000-0000-0000-000000000123");normal.setOwner(owner);put(normal,"targetDirection",first);var saved=normal.saveWithFullMetadata(l.registryAccess());var loaded=(EndericLaserBlockEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(normal.getBlockPos(),normal.getBlockState(),saved,l.registryAccess());loaded.setLevel(l);
   check(first.equals(get(loaded,"targetDirection"))&&owner.equals(get(loaded,"ownerId")),"saved-direction-and-owner-roundtrip-preserved");check(loaded.inventory.getItem(0).getCount()==2,"saved-inventory-roundtrip-preserved");
   out.addProperty("phase","passed");
  }
 }catch(Throwable e){out.addProperty("phase","failed");out.addProperty("error",e.toString());e.printStackTrace();}
 try{Files.writeString(Path.of("laser-target-regression.json"),out.toString());}catch(Exception e){throw new RuntimeException(e);}return 1;
 }
}
