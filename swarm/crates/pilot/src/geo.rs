//! The little vector maths that everything here needs.
use swarm_link::Vec3;

pub fn add(a: Vec3, b: Vec3) -> Vec3 { [a[0] + b[0], a[1] + b[1], a[2] + b[2]] }
pub fn sub(a: Vec3, b: Vec3) -> Vec3 { [a[0] - b[0], a[1] - b[1], a[2] - b[2]] }
pub fn mul(a: Vec3, k: f64) -> Vec3 { a.map(|x| x * k) }
pub fn dot(a: Vec3, b: Vec3) -> f64 { a[0] * b[0] + a[1] * b[1] + a[2] * b[2] }
pub fn len(a: Vec3) -> f64 { dot(a, a).sqrt() }
/// The same direction, one block long. East when there is no direction.
pub fn unit(a: Vec3) -> Vec3 { let l = len(a); if l < 1e-9 { [1., 0., 0.] } else { mul(a, 1. / l) } }
/// Yaw and pitch in degrees, as the game counts them.
pub fn look(d: Vec3) -> [f32; 2] { [(-d[0]).atan2(d[2]).to_degrees() as f32, (-d[1].atan2(d[0].hypot(d[2]))).to_degrees() as f32] }
