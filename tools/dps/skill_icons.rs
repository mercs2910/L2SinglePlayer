//! Export the icons the native client actually resolves, including #pair# and
//! #mass variants. No game window, server connection or character is needed.
use killer_assets::{
    client::Client,
    textures::{TextureBank, TextureFormatKind, raw_image, write_png},
};
use std::{env, io, path::Path};

fn main() {
    let args: Vec<_> = env::args_os().collect();
    let mut client = Client::open(Path::new(&args[1])).expect("open game client");
    let tables = client.tables().expect("load client skills");
    let mut bank = TextureBank::new();
    for line in io::stdin().lines() {
        let id: u32 = line.unwrap().parse().unwrap();
        let skill = tables
            .skillgrp
            .get(&(id, 1))
            .unwrap_or_else(|| panic!("missing skill {id}"));
        let texture = bank.texture(client.catalog(), &skill.icon);
        assert_eq!((texture.width, texture.height), (32, 32), "skill {id}");
        let path = Path::new(&args[2]).join(format!("{id}.png"));
        if texture.format == TextureFormatKind::Rgba8 {
            write_png(&path, texture.width, texture.height, &texture.mips[0]).unwrap();
        } else {
            let raw = client.catalog().texture_raw(&skill.icon).unwrap();
            let image = raw_image(&raw).unwrap();
            write_png(&path, image.width, image.height, &image.rgba).unwrap();
        }
    }
}
