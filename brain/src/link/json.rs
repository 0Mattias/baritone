//! Just enough JSON for one object on a line.

use std::fmt;

#[derive(Clone, Debug, PartialEq)]
pub enum Json {
    Null,
    Bool(bool),
    Num(f64),
    Str(String),
    List(Vec<Json>),
    Map(Vec<(String, Json)>),
}

pub const NULL: Json = Json::Null;

impl Json {
    pub fn read(text: &str) -> Option<Json> {
        let mut r = Reader { s: text.as_bytes(), at: 0 };
        let v = r.value(0)?;
        r.space();
        (r.at == r.s.len()).then_some(v)
    }

    pub fn map() -> Json {
        Json::Map(Vec::new())
    }

    pub fn with(mut self, key: &str, v: impl Into<Json>) -> Json {
        if let Json::Map(m) = &mut self {
            m.push((key.into(), v.into()));
        }
        self
    }

    /// The field, or null
    pub fn get(&self, key: &str) -> &Json {
        match self {
            Json::Map(m) => m.iter().find(|e| e.0 == key).map_or(&NULL, |e| &e.1),
            _ => &NULL,
        }
    }

    pub fn has(&self, key: &str) -> bool {
        *self.get(key) != NULL
    }

    pub fn num(&self) -> Option<f64> {
        if let Json::Num(n) = self { Some(*n) } else { None }
    }

    pub fn f(&self) -> f64 {
        self.num().unwrap_or(0.0)
    }

    pub fn text(&self) -> Option<&str> {
        if let Json::Str(s) = self { Some(s) } else { None }
    }

    pub fn is(&self) -> bool {
        *self == Json::Bool(true)
    }

    pub fn list(&self) -> &[Json] {
        if let Json::List(l) = self { l } else { &[] }
    }

    pub fn entries(&self) -> &[(String, Json)] {
        if let Json::Map(m) = self { m } else { &[] }
    }

    /// Three numbers
    pub fn spot(&self) -> Option<[f64; 3]> {
        let l = self.list();
        Some([l.first()?.num()?, l.get(1)?.num()?, l.get(2)?.num()?])
    }
}

impl From<bool> for Json {
    fn from(v: bool) -> Json {
        Json::Bool(v)
    }
}
impl From<&str> for Json {
    fn from(v: &str) -> Json {
        Json::Str(v.into())
    }
}
impl From<String> for Json {
    fn from(v: String) -> Json {
        Json::Str(v)
    }
}
impl<T: Into<Json>> From<Vec<T>> for Json {
    fn from(v: Vec<T>) -> Json {
        Json::List(v.into_iter().map(Into::into).collect())
    }
}
impl<T: Into<Json>, const N: usize> From<[T; N]> for Json {
    fn from(v: [T; N]) -> Json {
        Json::List(v.into_iter().map(Into::into).collect())
    }
}
macro_rules! numbers {
    ($($t:ty)*) => { $(impl From<$t> for Json { fn from(v: $t) -> Json { Json::Num(v as f64) } })* };
}
numbers!(f64 i32 i64 u32 u64 usize);

impl fmt::Display for Json {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Json::Null => f.write_str("null"),
            Json::Bool(b) => write!(f, "{b}"),
            Json::Num(n) => write!(f, "{n}"),
            Json::Str(s) => quoted(s, f),
            Json::List(l) => {
                f.write_str("[")?;
                for (i, v) in l.iter().enumerate() {
                    if i > 0 {
                        f.write_str(",")?;
                    }
                    write!(f, "{v}")?;
                }
                f.write_str("]")
            }
            Json::Map(m) => {
                f.write_str("{")?;
                for (i, (k, v)) in m.iter().enumerate() {
                    if i > 0 {
                        f.write_str(",")?;
                    }
                    quoted(k, f)?;
                    write!(f, ":{v}")?;
                }
                f.write_str("}")
            }
        }
    }
}

fn quoted(s: &str, f: &mut fmt::Formatter<'_>) -> fmt::Result {
    f.write_str("\"")?;
    for c in s.chars() {
        match c {
            '"' => f.write_str("\\\"")?,
            '\\' => f.write_str("\\\\")?,
            c if (c as u32) < 32 => write!(f, "\\u{:04x}", c as u32)?,
            c => write!(f, "{c}")?,
        }
    }
    f.write_str("\"")
}

struct Reader<'a> {
    s: &'a [u8],
    at: usize,
}

impl Reader<'_> {
    fn space(&mut self) {
        while self.s.get(self.at).is_some_and(|c| c.is_ascii_whitespace()) {
            self.at += 1;
        }
    }

    fn eat(&mut self, c: u8) -> Option<()> {
        self.space();
        (self.s.get(self.at) == Some(&c)).then(|| self.at += 1)
    }

    fn word(&mut self, w: &str, v: Json) -> Option<Json> {
        self.s[self.at..].starts_with(w.as_bytes()).then(|| {
            self.at += w.len();
            v
        })
    }

    fn value(&mut self, deep: u32) -> Option<Json> {
        if deep > 64 {
            return None;
        }
        self.space();
        match *self.s.get(self.at)? {
            b'{' => {
                self.at += 1;
                let mut m = Vec::new();
                if self.eat(b'}').is_some() {
                    return Some(Json::Map(m));
                }
                loop {
                    self.space();
                    let k = self.string()?;
                    self.eat(b':')?;
                    m.push((k, self.value(deep + 1)?));
                    if self.eat(b',').is_none() {
                        self.eat(b'}')?;
                        return Some(Json::Map(m));
                    }
                }
            }
            b'[' => {
                self.at += 1;
                let mut l = Vec::new();
                if self.eat(b']').is_some() {
                    return Some(Json::List(l));
                }
                loop {
                    l.push(self.value(deep + 1)?);
                    if self.eat(b',').is_none() {
                        self.eat(b']')?;
                        return Some(Json::List(l));
                    }
                }
            }
            b'"' => self.string().map(Json::Str),
            b't' => self.word("true", Json::Bool(true)),
            b'f' => self.word("false", Json::Bool(false)),
            b'n' => self.word("null", Json::Null),
            _ => {
                let from = self.at;
                while self.s.get(self.at).is_some_and(|c| matches!(c, b'0'..=b'9' | b'-' | b'+' | b'.' | b'e' | b'E')) {
                    self.at += 1;
                }
                std::str::from_utf8(&self.s[from..self.at]).ok()?.parse().ok().map(Json::Num)
            }
        }
    }

    fn string(&mut self) -> Option<String> {
        if self.s.get(self.at) != Some(&b'"') {
            return None;
        }
        self.at += 1;
        let mut out = Vec::new();
        loop {
            let c = *self.s.get(self.at)?;
            self.at += 1;
            match c {
                b'"' => return String::from_utf8(out).ok(),
                b'\\' => {
                    let c = *self.s.get(self.at)?;
                    self.at += 1;
                    let c = match c {
                        b'n' => '\n',
                        b't' => '\t',
                        b'r' => '\r',
                        b'b' => '\u{8}',
                        b'f' => '\u{c}',
                        b'u' => {
                            let n = u32::from_str_radix(std::str::from_utf8(self.s.get(self.at..self.at + 4)?).ok()?, 16).ok()?;
                            self.at += 4;
                            char::from_u32(n).unwrap_or('\u{fffd}')
                        }
                        other => other as char,
                    };
                    out.extend(c.encode_utf8(&mut [0; 4]).as_bytes());
                }
                c => out.push(c),
            }
        }
    }
}

#[test]
fn there_and_back() {
    let s = r#"{"k":"order","n":-3,"to":[1.5,64,-2],"act":{"do":"a \"b\" \\"},"x":[],"y":{},"b":true,"z":null}"#;
    assert_eq!(Json::read(s).unwrap().to_string(), s);
    assert_eq!(Json::read("[1,]"), None);
    assert_eq!(Json::read("{\"a\":1} x"), None);
}
