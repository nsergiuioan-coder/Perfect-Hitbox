from swarm import *
src=(root/'server.py').read_text()
src=src.replace("f=root/'results'/sha(product)[:12]/('grid' if grid else 'dedicated')","f=profiles/'dedicated'")
src=src.replace("for item in read(root/'downloads.json').values():shutil.copy(root/'external'/item['file'],mods)","shutil.copytree(base/'mods',mods,dirs_exist_ok=True)")
src=src.replace("(f.parent/'sync' if os.getenv('SYNC_CACHE') else extra)/'cache'","base/'config/perfecthitbox'").replace("shutil.copy(extra/'rays.txt',game)","pass").replace("(root/'Grid.java').read_text()","body").replace("-Xmx4G","-Xmx5G")
lab=(root/'SpeciesLab.java').read_text()
body="""var id=ResourceLocation.parse("cobblemon:pokemon");
        var type=BuiltInRegistries.ENTITY_TYPE.get(id);
        var rows=new ArrayList<String>();
        rows.add("species,width,height,mask,tag");
        var list=new TreeMap<String,Object>();
        try {
            var registry=Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonSpecies");
            for(var item:(Collection<?>)registry.getMethod("getImplemented").invoke(null))list.put(key(item),item);
            var lookup=perfecthitbox.PoseSync.class.getDeclaredMethod("get",ResourceLocation.class);
            lookup.setAccessible(true);
            if(lookup.invoke(null,id)==null)throw new AssertionError("cache missing");
        }catch(Exception e){throw new RuntimeException(e);}
        int index=0;
        for(var entry:list.entrySet()){
            int number=++index;
            h.runAfterDelay(3+number,()->{
                double x=o.getX()+.5,y=o.getY(),z=o.getZ()+.5;
                var name=entry.getKey();
                Mob mob=null;
                try{
                    mob=(Mob)make(entry.getValue(),level,type);
                    mob.setNoGravity(true);mob.setNoAi(true);mob.setPersistenceRequired();
                    mob.moveTo(x,y,z,0,0);pose(mob);
                    if(!level.addFreshEntity(mob)||!identity(mob).equals(name))throw new AssertionError(name);
                    var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
                    range.setBaseValue(range.getBaseValue()+20-player.entityInteractionRange());
                    String tag="none";
                    var values=mob.getEntityData().getNonDefaultValues();
                    if(values!=null)for(var field:values)if(name.equals(String.valueOf(field.value())))tag=field.id()+"_"+field.value().getClass().getName();
""" + lab[lab.index('                    double w=mob'):lab.index('                    batch.add')] + """
                    rows.add(name+","+w+","+h+","+bits+","+tag);
                    if(number%100==0||number==list.size())Files.write(Path.of("grid.csv"),rows);
                }catch(Exception e){throw new RuntimeException(e);}
                finally{if(mob!=null)mob.discard();}
                if(number==list.size())h.succeed();
            });
        }
    }
""".replace('","+h+', '","+height+') + lab[lab.index('    private Object make'):lab.index('    @SubscribeEvent')].replace('private Object make','private static Object make').replace('Level','net.minecraft.world.level.Level')+'}'
body=body.replace(',h=mob.getBbHeight()',',height=mob.getBbHeight()').replace('*.106*h;', '*.106*height;')
if os.getenv("MATCH_NBT"):
 src=src.replace("base/'config/perfecthitbox'", "profiles/'frozen'")
 src=src.replace("  (game/'config').mkdir()", "  shutil.copy(profiles/'species/entities.snbt',game)\n  (game/'config').mkdir()")
 body=body.replace("var list=new TreeMap", """var snapshots=new HashMap<String,net.minecraft.nbt.CompoundTag>();
        try{for(String line:Files.readAllLines(Path.of("entities.snbt"))){
            int space=line.indexOf(' ');
            snapshots.put(line.substring(0,space),net.minecraft.nbt.TagParser.parseTag(line.substring(space+1)));
        }}catch(Exception ex){throw new RuntimeException(ex);}
        var list=new TreeMap""").replace("mob=(Mob)make(entry.getValue(),level,type);","mob=(Mob)make(entry.getValue(),level,type);mob.load(snapshots.get(name));")
exec(src)
