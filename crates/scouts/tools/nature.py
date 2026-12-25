"""nature.py OUT FILES...: which blocks belong to each kind of the game's own structures, counted in worlds that nobody ever played in"""
import json,sys,collections as C
K=C.defaultdict(C.Counter); N=C.Counter()
name=lambda t: next((q for q in ('village','ruined_portal','shipwreck','ocean_ruin','mineshaft') if t.startswith(q)),t)
for f in sys.argv[2:]:
    R={tuple(r['at']):r for r in map(json.loads,open(f))}
    for at,r in R.items():
        near=set(name(t) for dx in (-1,0,1) for dz in (-1,0,1) for t in R.get((at[0]+dx,at[1]+dz),{}).get('truth',[]))
        tr=set(name(t) for t in r.get('truth',[]))
        if len(near)==1:
            t=next(iter(near)); N[t]+=1
            for k in r.get('has',{}):
                if k[0]!='+': K[t][k]+=1
DUN={'spawner','mossy_cobblestone'}
out={t:sorted(k for k in K[t] if not (k in DUN and t not in ('jungle_pyramid','ruined_portal','ocean_ruin','stronghold','fortress','trail_ruins') )) for t in sorted(K)}
import re
src=open('PLAIN_JAVA/src/main/java/baritone/process/swarm/SwarmPlain.java').read(); PLAIN=set(' '.join(re.findall(r'"([^"]*)"',src)).split())
T=json.load(open('t.json'))
BUILT={'desert_pyramid':'chest chiseled_sandstone cut_sandstone sandstone_stairs sandstone_slab smooth_sandstone blue_terracotta tnt stone_pressure_plate suspicious_sand','swamp_hut':'spruce_planks spruce_stairs oak_fence cauldron crafting_table potted_red_mushroom','desert_well':'sandstone_slab suspicious_sand',
 'stronghold':'stone_bricks mossy_stone_bricks cracked_stone_bricks chiseled_stone_bricks infested_stone_bricks infested_mossy_stone_bricks infested_cracked_stone_bricks infested_chiseled_stone_bricks stone_brick_stairs stone_brick_slab smooth_stone_slab iron_bars iron_door oak_door stone_button oak_planks oak_fence bookshelf cobweb ladder torch wall_torch chest cobblestone cobblestone_stairs end_portal_frame end_portal spawner',
 'fortress':'nether_bricks nether_brick_fence nether_brick_stairs nether_brick_slab nether_wart chest spawner','monument':'prismarine prismarine_bricks dark_prismarine sea_lantern wet_sponge gold_block',
 'mineshaft':'oak_planks dark_oak_planks oak_fence dark_oak_fence cobweb rail chain chest wall_torch spawner','buried_treasure':'chest','jungle_pyramid':'cobblestone mossy_cobblestone cobblestone_stairs lever tripwire tripwire_hook dispenser sticky_piston redstone_wire repeater chest chiseled_stone_bricks'}
for t in out: out[t]=[k for k in out[t] if k!='obsidian'] # lava and water make it anywhere
for t in set(T)|set(BUILT): out[t]=sorted((set(out.get(t,[]))|set(T.get(t,[]))|set(BUILT.get(t,'').split()))-PLAIN-{'jigsaw','structure_block','structure_void','barrier','diamond_block' if t!='mansion' else ''})
out['dungeon']=['chest','cobblestone','mossy_cobblestone','spawner']; out['fossil']=['bone_block']
json.dump(out,open(sys.argv[1],'w'),indent=0,sort_keys=True); print({t:(N[t],len(out.get(t,[]))) for t in out})
