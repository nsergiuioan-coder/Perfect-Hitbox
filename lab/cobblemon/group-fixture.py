from swarm import *
os.environ['MATCH_NBT']='1'
exec((root/'swarm_ded.py').read_text().replace("profiles/'dedicated'","profiles/'grouped'").replace("int index=0;","var active=new ArrayList<Mob>(); int index=0;").replace("double x=o.getX()+.5,y=o.getY(),z=o.getZ()+.5;","double x=o.getX()+.5,y=o.getY(),z=o.getZ()+.5+42-((number-1)%5)*10;").replace("if(mob!=null)mob.discard();","if(mob!=null)active.add(mob);if(number%5==0){for(var e:active)e.discard();active.clear();}"))
