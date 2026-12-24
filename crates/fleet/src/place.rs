//! Where bots are, as far as that decides who can meet whom. Bots say it themselves, older ones don't.

use serde::Serialize;

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize)]
pub struct Place {
    /// The server's address as that bot's game has it. Empty when it doesn't know.
    pub server: String,
    /// For instance `minecraft:the_nether`.
    pub dim: String,
    /// Rock overhead everywhere. Bots find their way through there and land, and can't circle or fly straight at anybody.
    pub roof: bool,
}

/// Two addresses of the same server, as far as that shows. One that isn't known may be any.
pub fn same_server(a: &str, b: &str) -> bool { let (a, b) = (plain(a), plain(b)); a.is_empty() || b.is_empty() || a == b }
fn plain(s: &str) -> String {
    let s = s.trim().to_lowercase();
    // The usual port goes without saying. An address with more than one colon in it is an IPv6 one without a port.
    let s = s.strip_suffix(":25565").unwrap_or(&s).trim_end_matches('.');
    let (host, port) = match s.rsplit_once(':') { Some((h, p)) if !h.contains(':') || h.ends_with(']') => (h, Some(p)), _ => (s, None) };
    let host = if matches!(host, "127.0.0.1" | "[::1]" | "::1" | "0.0.0.0") { "localhost" } else { host };
    match port { Some(p) => format!("{host}:{p}"), None => host.into() }
}

/// A dimension in words.
pub fn word(dim: &str) -> String {
    match dim { "minecraft:overworld" => "the Overworld".into(), "minecraft:the_nether" => "the Nether".into(), "minecraft:the_end" => "the End".into(), "" => "a place it doesn't name".into(), d => d.strip_prefix("minecraft:").unwrap_or(d).into() }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn one_server_has_many_names() {
        for (a, b) in [("localhost", "127.0.0.1:25565"), ("Play.Example.org", "play.example.org.:25565"), ("[::1]:4000", "localhost:4000"), ("", "anything"), ("::1", "localhost")] { assert!(same_server(a, b), "{a} {b}"); }
        for (a, b) in [("localhost:25566", "localhost"), ("a.org", "b.org"), ("a.org:1", "a.org:2"), ("singleplayer of A", "singleplayer of B")] { assert!(!same_server(a, b), "{a} {b}"); }
    }
}
