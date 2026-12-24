//! What the brain can tell a bot to do, and whether Baritone can do it today.

use crate::things::Item;

/// Blocks to look for. Baritone knows where they are in every loaded chunk, also behind stone
#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Find {
    Logs,
    Stone,
    Coal,
    Iron,
    Gold,
    Diamond,
    Gravel,
    Obsidian,
    Hay,
    Bed,
    Netherrack,
    EndStone,
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Gate {
    Nether,
    End,
    /// The small one that opens when the dragon is dead. It takes a thrown pearl or a crawl
    Gateway,
}

#[derive(Clone, PartialEq, Debug)]
pub enum Order {
    /// Stand still
    Wait,
    /// Dig until `n` of what it drops is in the bag
    Mine { what: Find, n: u32 },
    Go { x: f64, z: f64 },
    /// Over nothing, putting blocks under its feet
    Bridge { x: f64, z: f64 },
    /// Down to so many blocks under the surface
    Down { deep: f64 },
    /// Straight up out of a mine
    Surface,
    /// Away from here, whatever is in the way
    Flee { x: f64, z: f64 },
    /// Dig in and close the hole
    Hide,
    /// Out of lava or fire, the nearest way
    GetOut,
    /// Walk to what lies on the ground and pick it up
    Fetch { x: f64, z: f64 },
    /// A crafting table, a furnace, a chest or a bed
    Place(Item),
    /// Dig up one of our own beds, tables, furnaces
    PickUp(Item),
    Craft { item: Item, n: u32 },
    Smelt { item: Item, n: u32 },
    Eat(Item),
    Wear(Item),
    Fight { id: u32 },
    /// Build a low roof, look endermen in the eye and hit them from under it. They are too tall to come in
    Ambush,
    /// Animals, for meat or wool
    Hunt { wool: bool },
    Sleep,
    /// Click a bed so that this is where the bot comes back after dying
    SetSpawn,
    Put { goods: Vec<(Item, u32)> },
    Take { goods: Vec<(Item, u32)> },
    Drop { item: Item, n: u32 },
    FillBucket,
    /// Water over lava, until there are `n` blocks of obsidian to dig
    Pour { n: u32 },
    BuildPortal,
    LightPortal,
    Enter(Gate),
    /// Throw an eye of ender and look where it goes
    ThrowEye,
    /// Put eyes into the frames of the End portal
    FillFrames,
    FightDragon,
    /// Up into the ship, and hit the frame that the elytra hangs in
    TakeElytra,
    /// Off the edge. Only for a bot that hangs over the void without a single block left, because nothing else gets it anywhere
    Jump,
    Respawn,
}

/// What a bot has to be able to do, one level below orders
#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Skill {
    Walk,
    Dig,
    PlaceBlock,
    Chests,
    /// Say what it carries, how it is and what is around it
    Report,
    /// Click in windows: crafting, furnace, armour, throwing things away
    Window,
    /// Eat, throw an eye, shoot a bow
    UseInHand,
    /// Use what it holds on a block: bed, bucket, flint and steel, an eye into its frame
    UseOnBlock,
    Hit,
    Respawn,
    /// Walk into the End portal, or off an edge. Baritone never does either
    StepIn,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Status {
    /// A command or a setting that the fork's main branch has
    Today,
    /// Written, on a branch of its own that is not merged and not flown
    Branch,
    Missing,
}

impl Skill {
    pub const ALL: [Skill; 11] = [
        Skill::Walk,
        Skill::Dig,
        Skill::PlaceBlock,
        Skill::Chests,
        Skill::Report,
        Skill::Window,
        Skill::UseInHand,
        Skill::UseOnBlock,
        Skill::Hit,
        Skill::Respawn,
        Skill::StepIn,
    ];

    pub fn status(self) -> Status {
        match self {
            Skill::Walk | Skill::Dig | Skill::PlaceBlock => Status::Today,
            Skill::Chests => Status::Branch,
            _ => Status::Missing,
        }
    }

    pub fn words(self) -> &'static str {
        match self {
            Skill::Walk => "walk",
            Skill::Dig => "dig",
            Skill::PlaceBlock => "place blocks",
            Skill::Chests => "use chests",
            Skill::Report => "say how it is",
            Skill::Window => "craft and smelt",
            Skill::UseInHand => "eat and throw",
            Skill::UseOnBlock => "use a thing on a block",
            Skill::Hit => "hit",
            Skill::Respawn => "respawn",
            Skill::StepIn => "step into the End portal",
        }
    }
}

/// The skills a bot has
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub struct Can(pub u16);

impl Can {
    pub const ALL: Can = Can(u16::MAX);

    pub fn none() -> Can {
        Can(0)
    }

    pub fn today() -> Can {
        Skill::ALL.into_iter().filter(|s| s.status() == Status::Today).fold(Can(0), Can::with)
    }

    pub fn with(self, skill: Skill) -> Can {
        Can(self.0 | 1 << skill as u16)
    }

    pub fn without(self, skill: Skill) -> Can {
        Can(self.0 & !(1 << skill as u16))
    }

    pub fn has(self, skill: Skill) -> bool {
        self.0 & (1 << skill as u16) != 0
    }

    pub fn may(self, order: &Order) -> bool {
        order.skills().iter().all(|&s| self.has(s))
    }
}

impl Order {
    /// What a bot needs to be able to do for it
    pub fn skills(&self) -> &'static [Skill] {
        use Order::*;
        use Skill::*;
        match self {
            Wait => &[],
            Mine { .. } | Surface | Down { .. } | PickUp(_) | Order::Fetch { .. } => &[Walk, Dig],
            Go { .. } | Flee { .. } | GetOut => &[Walk],
            Jump => &[StepIn],
            Bridge { .. } | Place(_) | BuildPortal => &[Walk, PlaceBlock],
            // at once, and not when a building plan gets round to it
            Hide => &[PlaceBlock, UseOnBlock],
            Ambush => &[PlaceBlock, Hit],
            Craft { .. } | Smelt { .. } | Wear(_) | Drop { .. } => &[Window],
            Eat(_) | ThrowEye => &[UseInHand],
            Fight { .. } | Hunt { .. } => &[Walk, Hit],
            Sleep | SetSpawn | FillBucket | LightPortal | FillFrames => &[Walk, UseOnBlock],
            Pour { .. } => &[Walk, UseOnBlock],
            Put { .. } | Take { .. } => &[Chests],
            Enter(Gate::Nether) => &[Walk],
            Enter(Gate::End) => &[StepIn],
            Enter(Gate::Gateway) => &[StepIn, UseInHand],
            FightDragon => &[Walk, Hit, UseInHand],
            TakeElytra => &[Walk, PlaceBlock, Hit],
            Order::Respawn => &[Skill::Respawn],
        }
    }

    pub fn status(&self) -> Status {
        self.skills().iter().map(|s| s.status()).fold(Status::Today, |a, b| match (a, b) {
            (Status::Missing, _) | (_, Status::Missing) => Status::Missing,
            (Status::Branch, _) | (_, Status::Branch) => Status::Branch,
            _ => Status::Today,
        })
    }

    /// One word for the kind of order
    pub fn kind(&self) -> &'static str {
        use Order::*;
        match self {
            Wait => "wait",
            Mine { .. } => "mine",
            Go { .. } => "go",
            Bridge { .. } => "bridge",
            Surface => "surface",
            Down { .. } => "down",
            Flee { .. } => "flee",
            Hide => "hide",
            GetOut => "get out",
            Fetch { .. } => "fetch",
            Place(_) => "place",
            PickUp(_) => "pick up",
            Craft { .. } => "craft",
            Smelt { .. } => "smelt",
            Eat(_) => "eat",
            Wear(_) => "wear",
            Fight { .. } => "fight",
            Ambush => "ambush",
            Hunt { .. } => "hunt",
            Sleep => "sleep",
            SetSpawn => "set spawn",
            Put { .. } => "put",
            Take { .. } => "take",
            Drop { .. } => "drop",
            FillBucket => "fill bucket",
            Pour { .. } => "pour",
            BuildPortal => "build portal",
            LightPortal => "light portal",
            Enter(_) => "enter",
            ThrowEye => "throw eye",
            FillFrames => "fill frames",
            FightDragon => "dragon",
            TakeElytra => "take elytra",
            Jump => "jump",
            Respawn => "respawn",
        }
    }

    pub fn words(&self) -> String {
        use Order::*;
        let goods = |g: &[(Item, u32)]| g.iter().map(|(i, n)| format!("{n} {i}")).collect::<Vec<_>>().join(", ");
        match self {
            Mine { what, n } => format!("mine {} until {n}", format!("{what:?}").to_lowercase()),
            Go { x, z } => format!("go to {x:.0} {z:.0}"),
            Bridge { x, z } => format!("bridge to {x:.0} {z:.0}"),
            Flee { x, z } => format!("run to {x:.0} {z:.0}"),
            Fetch { x, z } => format!("fetch what lies at {x:.0} {z:.0}"),
            Place(i) => format!("place a {i}"),
            PickUp(i) => format!("pick up the {i}"),
            Craft { item, n } => format!("craft {n} {item}"),
            Smelt { item, n } => format!("smelt {n} {item}"),
            Eat(i) => format!("eat {i}"),
            Wear(i) => format!("put on {i}"),
            Hunt { wool } => if *wool { "hunt sheep".into() } else { "hunt animals".into() },
            Put { goods: g } => format!("put away {}", goods(g)),
            Take { goods: g } => format!("take {}", goods(g)),
            Drop { item, n } => format!("throw away {n} {item}"),
            Pour { n } => format!("make {n} obsidian"),
            Enter(g) => format!("enter the {}", match g { Gate::Nether => "Nether portal", Gate::End => "End portal", Gate::Gateway => "gateway" }),
            FightDragon => "fight the dragon".into(),
            other => other.kind().into(),
        }
    }
}
