package net.minecraft.world.phys;
public class Vec3 {
 public static final Vec3 ZERO = new Vec3(0,0,0);
 public final double x,y,z;
 public Vec3(double x,double y,double z){this.x=x;this.y=y;this.z=z;}
 public Vec3 add(double a,double b,double c){return new Vec3(x+a,y+b,z+c);}
 public Vec3 add(Vec3 v){return add(v.x,v.y,v.z);}
 public Vec3 subtract(Vec3 v){return new Vec3(x-v.x,y-v.y,z-v.z);}
 public Vec3 subtract(double a,double b,double c){return new Vec3(x-a,y-b,z-c);}
 public Vec3 scale(double s){return new Vec3(x*s,y*s,z*s);}
 public double dot(Vec3 v){return x*v.x+y*v.y+z*v.z;}
 public Vec3 cross(Vec3 v){return new Vec3(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
 public double length(){return Math.sqrt(x*x+y*y+z*z);}
 public double lengthSqr(){return x*x+y*y+z*z;}
 public double distanceTo(Vec3 v){return subtract(v).length();}
 public double distanceToSqr(Vec3 v){return subtract(v).lengthSqr();}
 public String toString(){return "("+x+", "+y+", "+z+")";}
 public boolean equals(Object o){return o instanceof Vec3 v&&v.x==x&&v.y==y&&v.z==z;}
}
