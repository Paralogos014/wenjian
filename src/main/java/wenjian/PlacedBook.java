package wenjian;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;

public final class PlacedBook extends Block implements EntityBlock {
    static final IntegerProperty KIND=IntegerProperty.create("kind",0,4);
    static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE=Block.box(2,0,2,14,2,14);

    public PlacedBook(Properties props){super(props);}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(KIND,FACING);}
    @Override public BlockEntity newBlockEntity(BlockPos p,BlockState state){return new Copy(p,state);}
    @Override protected VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){return SHAPE;}
    @Override protected boolean canSurvive(BlockState s,LevelReader l,BlockPos p){return l.getBlockState(p.below()).isFaceSturdy(l,p.below(),Direction.UP);}
    @Override protected BlockState updateShape(BlockState s,Direction d,BlockState neighbor,LevelAccessor l,BlockPos p,BlockPos n) {
        return d==Direction.DOWN&&!s.canSurvive(l,p)?Blocks.AIR.defaultBlockState():s;
    }
    @Override protected BlockState rotate(BlockState s, Rotation r) {return s.setValue(FACING,r.rotate(s.getValue(FACING)));}
    @Override protected void onRemove(BlockState s,Level l,BlockPos p,BlockState next,boolean move) {
        if (!s.is(next.getBlock())&&!l.isClientSide && l.getBlockEntity(p) instanceof Copy copy)
            popResource(l,p,copy.take());
        super.onRemove(s,l,p,next,move);
    }
    static void place(ServerPlayer p,BlockPos pos,ItemStack stack,int kind) {
        Level l=p.level();
        var state=Wenjian.PLACED.get().defaultBlockState().setValue(KIND,kind).setValue(FACING,p.getDirection());
        if(!l.isInWorldBounds(pos)||!l.getWorldBorder().isWithinBounds(pos)||!l.isEmptyBlock(pos)
                ||!l.mayInteract(p,pos)||!p.mayUseItemAt(pos,Direction.UP,stack)||!state.canSurvive(l,pos)
                ||!l.isUnobstructed(state,pos,CollisionContext.empty()))return;
        var snapshot=net.neoforged.neoforge.common.util.BlockSnapshot.create(l.dimension(),l,pos);
        if(!l.setBlock(pos,state,Block.UPDATE_ALL))return;
        if(net.neoforged.neoforge.event.EventHooks.onBlockPlace(p,snapshot,Direction.UP)){
            snapshot.restore();return;
        }
        if(l.getBlockEntity(pos) instanceof Copy c)c.put(stack.split(1));
    }

    /** No update tag with item contents. Observers get only the cover type and direction. */
    static final class Copy extends BlockEntity {
        ItemStack item=ItemStack.EMPTY;
        Copy(BlockPos p,BlockState s){super(Wenjian.COPY.get(),p,s);}
        void put(ItemStack value){item=value;setChanged();}
        ItemStack take(){var old=item;put(ItemStack.EMPTY);return old;}
        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider regs){
            super.saveAdditional(tag,regs);
            if(!item.isEmpty())tag.put("Book",item.save(regs));
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider regs){
            super.loadAdditional(tag,regs);
            item=ItemStack.parseOptional(regs,tag.getCompound("Book"));
        }
    }
}
