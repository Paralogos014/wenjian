"""Build Wenjian's original 32 px voxel atlases and static 1.21.1 models.

Run with --check to verify committed files without writing. Standard library only.
The four item icons are immutable inputs. No document directory is read here.
"""
import argparse
import hashlib
import json
from pathlib import Path
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "src/main/resources/assets/wenjian"
KINDS = ("binder", "modern_book", "classic_book", "pocket_journal", "bamboo_scroll")
ICONS = {
    "notice": "9a22da67ee388e371431ed2bd5f0e5bfec00e480576741b444242bf69e6bca57",
    "freight": "806668ede333e9474ec4c8329be64bcde106f5576318f22f4ffcf31b003758d6",
    "works": "6d19401a75f0c0d29a71c287ee8932d5853d1d8d711d86ad27abe45af2bac231",
    "journal": "f4b1a49678006d7c3f0cb6db931333575543d8ec2d1e0767bf36fbc0927070fc",
}
FACES = ("north", "east", "south", "west", "up", "down")


def png(pixels):
    def chunk(kind, data):
        return (struct.pack(">I", len(data)) + kind + data
                + struct.pack(">I", zlib.crc32(kind + data)))
    header = struct.pack(">IIBBBBB", 32, 32, 8, 2, 0, 0, 0)
    raw = b"".join(b"\0" + bytes.fromhex("".join(row)) for row in pixels)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


class Book:
    """Upper-left 24×24 texels map to the 12×12 footprint, north at the top.
    The gutter contains 4×4 trim swatches. No translucent layers or special renderer.
    """
    def __init__(self, name, dark, cloth, edge):
        self.name = name
        self.dark, self.cloth, self.edge = dark, cloth, edge
        self.pixels = [[cloth] * 32 for _ in range(32)]
        self.parts = []
        self.uv = {}
        self.swatch("board", dark, dark, cloth, dark)
        self.swatch("edge", edge, cloth, cloth, dark)
        self.swatch("paper", "fff4da", "e5d5b3", "f2e6c9", "bca988")
        self.swatch("brass", "ffe6a0", "d9a34e", "c9853f", "824933")
        self.swatch("ribbon", "ec8560", "b04a3a", "bc5441", "6d302e")
        self.swatch("metal", "eff9fb", "b2c7c9", "83929c", "485161")

    def rect(self, x, y, w, h, color):
        assert 0 <= x < x+w <= 32 and 0 <= y < y+h <= 32
        for row in self.pixels[y:y+h]:
            row[x:x+w] = [color] * w

    def swatch(self, name, *colors):
        i = len(self.uv)
        assert i < 16 and len(colors) == 4
        x, y = (i % 8) * 4, 24 + 4 * (i // 8)
        for j, color in enumerate(colors):
            self.rect(x, y+j, 4, 1, color)
        self.uv[name] = [x/2, y/2, x/2+2, y/2+2]

    def part(self, a, b, material, cover=False):
        x, _, z = a
        u, _, v = b
        faces = {}
        for face in FACES:
            uv = ([x-2, z-2, u-2, v-2] if cover and face == "up"
                  else self.uv[material])
            faces[face] = {"uv": uv, "texture": "#atlas"}
        self.parts.append({"from": list(a), "to": list(b), "faces": faces})

    def bound(self, left, top, right, bottom):
        # Coordinates on the cover atlas; the binding wraps the page block.
        x, z, u, v = (n/2+2 for n in (left, top, right, bottom))
        self.part((x, 0, z), (u, .22, v), "board")
        self.part((x+1, .22, z+.25), (u-.25, 1.17, v-.25), "paper")
        self.part((x+1, 1.17, z), (u, 1.5, v), "edge", True)
        self.part((x, .22, z), (x+1, 1.5, v), "board", True)
        w, h = right-left, bottom-top
        self.rect(left, top, w, h, self.dark)
        self.rect(left+2, top+1, w-3, h-2, self.cloth)
        self.rect(left+1, top+1, 1, h-2, self.edge)
        self.rect(left+3, top+1, w-4, 1, self.edge)
        self.rect(left+3, top+1, 1, h-2, self.edge)
        self.rect(left+2, top+1, 1, h-2, self.dark)

    def model(self):
        key = "wenjian:block/" + self.name
        return {"ambientocclusion": False, "textures": {"particle": key, "atlas": key},
                "elements": self.parts}


def binder():
    b = Book("binder", "162539", "324f70", "5288a3")
    b.bound(2, 0, 22, 24)
    # Bent filing tabs, matte steel binder rings, printed label and a seal.
    b.part((12.75, .46, 3), (13.75, 1, 5.5), "brass")
    b.part((12.75, .46, 6), (13.75, 1, 8.5), "ribbon")
    b.part((12.75, .46, 9), (13.75, 1, 11.5), "metal")
    for z in (4, 11):
        b.part((3, 1.5, z), (4.9, 1.94, z+.75), "metal")
    b.rect(7, 3, 13, 16, b.dark)
    b.rect(7, 3, 12, 15, "f4f1d7")
    b.rect(8, 4, 4, 4, "386b94")
    b.rect(9, 5, 2, 2, "93cccf")
    b.rect(13, 4, 5, 1, "584f4f")
    b.rect(13, 6, 3, 1, "8e9794")
    for y, w in ((9, 9), (11, 10), (13, 6), (15, 4)):
        b.rect(8, y, w, 1, "697b84")
    b.rect(15, 14, 3, 3, "b54835")
    b.rect(16, 15, 1, 1, "fac582")
    b.rect(7, 20, 12, 1, "71b3be")
    return b


def modern():
    b = Book("modern_book", "092d35", "166366", "39988b")
    b.bound(3, 1, 21, 23)
    b.part((9.25, .45, 13.25), (10.25, .75, 14), "ribbon")
    # Abstract open pages around a four-pointed star.
    for i in range(5):
        y = 12 + i//2
        b.rect(8+i, y, 1, 4, "e4dcac")
        b.rect(18-i, y, 1, 4, "faf4cd")
        b.rect(8+i, y+4, 1, 1, "69b9a1")
        b.rect(18-i, y+4, 1, 1, "89d2b7")
    b.rect(13, 5, 1, 7, "f2cd87")
    b.rect(11, 8, 5, 1, "f2cd87")
    b.rect(12, 7, 3, 3, "fff3b8")
    for x, y in ((10, 5), (17, 6), (9, 10), (16, 10)):
        b.rect(x, y, 1, 1, "98d1ae")
    b.rect(9, 20, 9, 1, "8bcbb0")
    b.rect(18, 2, 2, 1, "99d9b7")
    return b


def classic():
    b = Book("classic_book", "48231f", "87402a", "b95e39")
    b.bound(3, 1, 21, 23)
    for z in (3.5, 11.5):
        b.part((3.25, 1.5, z), (4.65, 1.8, z+.65), "brass")
    b.part((11.25, 1.5, 7.25), (12.5, 1.88, 8.75), "brass")
    b.part((12.25, .22, 7.25), (12.5, 1.17, 8.75), "brass")
    for x in (8, 18):
        b.rect(x, 4, 1, 16, "552c25")
    for y in (4, 19):
        b.rect(8, y, 11, 1, "552c25")
        for x in (8, 18):
            b.rect(x-1, y-1, 3, 3, "d39a49")
            b.rect(x-1, y-1, 2, 1, "ffe59f")
            b.rect(x, y, 1, 1, "a05a2e")
    for i in range(-3, 4):
        half = 3-abs(i)
        b.rect(13-half, 12+i, 2*half+1, 1, "dda550")
        if half:
            b.rect(14-half, 12+i, 2*half-1, 1, "552c25")
    b.rect(13, 11, 1, 2, "85b8a3")
    return b


def journal():
    b = Book("pocket_journal", "373329", "777449", "ada55a")
    b.bound(5, 4, 19, 20)
    b.rect(10, 7, 6, 6, "54442c")
    b.rect(10, 7, 5, 5, "eaddbb")
    b.rect(11, 8, 3, 1, "554731")
    b.rect(11, 10, 2, 1, "887951")
    b.rect(10, 17, 4, 1, "d2b061")
    b.part((10, 1.5, 4), (10.7, 1.76, 12), "ribbon")
    b.part((10, .22, 3.84), (10.7, 1.76, 4), "ribbon")
    b.part((10, .22, 12), (10.7, 1.76, 12.16), "ribbon")
    b.part((9.77, 1.76, 9), (10.95, 2, 10), "brass")
    b.part((6.5, .5, 11.75), (7.25, .76, 12.75), "brass")
    return b


def bamboo():
    b = Book("bamboo_scroll", "58391e", "c6974c", "edc775")
    b.swatch("reed", "f3d684", "deaf57", "b08040", "78512e")
    for i in range(8):
        x = 2+i*1.5
        y = 1.58 if i in (0, 7) else 1.13 + (i%2)*.1
        z = 3.5 if i in (0, 7) else 3.75 + (i%3)*.1
        b.part((x, 0, z), (x+1.46, y, 16-z), "reed", True)
        b.rect(3*i, 0, 1, 24, "e8bd63" if i%2 else "f6d382")
        b.rect(3*i+2, 0, 1, 24, "8c5f2d")
        b.rect(3*i+1, 4, 1, 1, "a47438")
        b.rect(3*i+1, 18, 1, 1, "a47438")
        if i not in (0, 7):
            for j in range(3):
                k = (i*7+j*3)%5
                b.rect(3*i+1, 8+j*3, 1, 1+(k%2), "503b28")
                if k < 3:
                    b.rect(3*i, 9+j*3, 1, 1, "795534")
    for z in (5.05, 10.35):
        b.part((2.05, 1.1, z), (13.95, 1.73, z+.58), "ribbon")
        b.part((7.5, 1.73, z-.22), (8.55, 2, z+.8), "board")
    return b


def pose(rotation, scale, elevation):
    return {"rotation": rotation, "translation": [0, elevation, 0], "scale": [scale]*3}


def hand_model(name):
    # The same geometry as the placed book, recentered after tilting its cover toward the viewer.
    scale = 1.28 if name == "pocket_journal" else 1.07
    return {"parent": "wenjian:block/"+name, "gui_light": "front", "display": {
        "gui": pose([73, -9, 0], scale, round(2.05*scale, 2)),
        "ground": pose([0, 0, 0], .65, 4.7),
        "fixed": pose([90, 0, 0], 1, 0),
        "firstperson_righthand": pose([66, -15, 0], .82, 2.5),
        "firstperson_lefthand": pose([66, -15, 0], .82, 2.5),
        "thirdperson_righthand": pose([15, 0, 0], .72, 5),
        "thirdperson_lefthand": pose([15, 0, 0], .72, 5),
    }}


def build():
    files = {}

    def add(name, data):
        files[name+".json"] = (json.dumps(data, ensure_ascii=False, indent=2)+"\n").encode("utf-8")

    states = {}
    for k, book in enumerate((binder(), modern(), classic(), journal(), bamboo())):
        name = book.name
        assert KINDS[k] == name
        files["textures/block/"+name+".png"] = png(book.pixels)
        add("models/block/"+name, book.model())
        for degrees, facing in enumerate(("north", "east", "south", "west")):
            states[f"facing={facing},kind={k}"] = {"model": "wenjian:block/"+name, "y": degrees*90}
        if k != 2:
            add("models/item/"+("plain_binder" if k == 0 else name), hand_model(name))
    add("blockstates/placed_book", {"variants": states})

    overrides = []
    for value, (icon, digest) in enumerate(ICONS.items(), 19701):
        target = "textures/item/"+icon+".png"
        data = (OUT / target).read_bytes()
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError("Unexpected item icon: "+icon)
        files[target] = data
        add("models/item/"+icon, {"parent": "minecraft:item/generated",
                                   "textures": {"layer0": "wenjian:item/"+icon}})
        overrides.append({"predicate": {"custom_model_data": value}, "model": "wenjian:item/"+icon})
    # 1.21.1 uses thresholds. Prevent unrelated large values from selecting journal.
    overrides.append({"predicate": {"custom_model_data": 19705}, "model": "wenjian:item/plain_binder"})
    add("models/item/binder", {"parent": "wenjian:item/plain_binder", "overrides": overrides})

    names = {
        "key.wenjian.accept_card": ("查看出示的证件", "View presented document"),
        "key.categories.wenjian": ("文件", "Documents"),
        "itemGroup.wenjian": ("文件", "Documents"),
        "item.wenjian.binder": ("文件簿", "File Binder"),
        "item.wenjian.modern_book": ("现代装订书", "Modern Hardcover"),
        "item.wenjian.pocket_journal": ("袖珍手记", "Pocket Journal"),
        "item.wenjian.bamboo_scroll": ("竹简", "Bamboo Scroll"),
        "item.wenjian.field_notebook": ("观察笔记本", "Field Notebook"),
        "item.wenjian.statement": ("村庄证言", "Village Statement"),
        "wenjian.statement.mode": ("默认指控袭击村民。使用可切换为伤害家畜。", "Use to switch between attacking a villager and harming livestock."),
        "wenjian.statement.point": ("潜行对准附近玩家使用，可指认或改指他人。", "Sneak and use on a nearby player to name them or change your choice."),
        "wenjian.statement.sign": ("潜行对空使用，签署本村前一分钟内的指控。", "Sneak and use in the air to sign a claim about the past minute in this village."),
        "wenjian.statement.verify": ("使用查验署名和说法。证言不等于事实。", "Use to verify the signature and read the unverified claim."),
        "wenjian.statement.villager": ("袭击村民", "attacking a villager"),
        "wenjian.statement.livestock": ("伤害家畜", "harming livestock"),
        "wenjian.statement.near": ("请靠近并对准另一位看得见的玩家。", "Move closer and aim at another visible player."),
        "wenjian.statement.choose": ("说法为「%1$s」。潜行对准另一位玩家使用以指认。", "Claim of %1$s. Sneak and use on another player to name them."),
        "wenjian.statement.preview": ("证言草稿 · 指认 %1$s 在签发前一分钟内于本村%2$s。\n使用切换说法，潜行指认可换人。一分钟内潜行对空使用即可签署。", "Draft · You accuse %1$s of %2$s in this village in the minute before signing.\nUse to change the claim. Sneak and use on another player to change the name, or in the air to sign within one minute."),
        "wenjian.statement.air": ("请移开准星，潜行对空使用以签署。", "Aim away from players and blocks. Sneak and use in the air to sign."),
        "wenjian.statement.read": ("村庄证言 · 署名 %1$s\n指认 %2$s 在签发前一分钟内于本村%3$s。\n说法未经核实。证言还可查验 %4$s 秒。", "Village Statement · Signed by %1$s\n%2$s is accused of %3$s in this village in the minute before signing.\nUnverified claim. The signature can be checked for another %4$s seconds."),
        "wenjian.statement.invalid": ("证言已过期，或本世界无法核实署名。", "The statement has expired or cannot be verified in this world."),
        "wenjian.statement.wait": ("两次签署请间隔至少 5 秒。", "Wait at least 5 seconds between signatures."),
        "wenjian.statement.duplicate": ("你已为这项指控签过字，现有证言仍有效。", "You already have a valid statement for this accusation."),
        "wenjian.statement.full": ("有效证言已达上限，请等旧证言到期。", "The statement limit has been reached. Wait for an older entry to expire."),
        "wenjian.field.hint": ("带在背包或副手，自动记下最近 32 条观察。", "Carry in your inventory or offhand to keep 32 observations."),
        "wenjian.field.controls": ("使用翻阅本人的记录，潜行使用切换自动记录。", "Use to read your notes. Sneak and use to toggle recording."),
        "wenjian.field.active": ("观察笔记本已开启自动记录", "Recording observations automatically"),
        "wenjian.field.paused": ("已暂停自动记录，原有笔记仍可翻阅", "Recording paused. Your existing notes are still available."),
        "wenjian.field.mode_on": ("自动记录中", "Recording"),
        "wenjian.field.mode_off": ("记录已暂停", "Paused"),
        "wenjian.field.empty": ("暂时没有记录。携带笔记本，遇到支持记录的事件后再来翻阅。\n\n潜行使用可开启或暂停记录。换一本也能看到自己的笔记。", "No entries yet. Carry this notebook to record supported events.\n\nSneak and use to pause or resume. Any field notebook opens your own notes."),
        "block.wenjian.placed_book": ("平放的书", "Laid Book"),
    }
    for index, language in enumerate(("zh_cn", "en_us")):
        add("lang/"+language, {key: value[index] for key, value in names.items()})
    return files


def validate(files):
    models = {key[7:-5]: json.loads(value) for key, value in files.items() if key.startswith("models/")}
    for name, model in models.items():
        parent = model.get("parent", "")
        if parent:
            assert parent == "minecraft:item/generated" or parent.removeprefix("wenjian:") in models
        for texture in model.get("textures", {}).values():
            assert "textures/"+texture.removeprefix("wenjian:")+".png" in files
        for part in model.get("elements", []):
            assert all(lo <= a < b <= hi for lo, a, b, hi in zip((2, 0, 2), part["from"], part["to"], (14, 2, 14)))
            assert set(part["faces"]) == set(FACES)
            for face in part["faces"].values():
                x, y, u, v = face["uv"]
                assert face["texture"] == "#atlas" and 0 <= x < u <= 16 and 0 <= y < v <= 16
    variants = json.loads(files["blockstates/placed_book.json"])["variants"]
    assert len(variants) == 20
    for k, kind in enumerate(KINDS):
        assert models["block/"+kind]["elements"]
        for yaw, facing in enumerate(("north", "east", "south", "west")):
            variant = variants[f"facing={facing},kind={k}"]
            assert variant == {"model": "wenjian:block/"+kind, "y": yaw*90}
    binder_model = models["item/binder"]
    for value, icon in enumerate(("plain_binder", *ICONS, "plain_binder"), 19700):
        selected = binder_model["parent"]
        for choice in binder_model["overrides"]:
            if choice["predicate"]["custom_model_data"] <= value:
                selected = choice["model"]
        assert selected == "wenjian:item/"+icon and "item/"+icon in models


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify the assets without writing")
    args = parser.parse_args()
    files = build()
    validate(files)
    for name, data in files.items():
        path = OUT / name
        if not args.check:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        actual = path.read_bytes()
        if name.endswith(".json"):
            actual = actual.replace(b"\r\n", b"\n")
        if actual != data:
            raise ValueError("Out-of-date resource: "+name)
    print(f"Verified {len(files)} resources, 20 placement variants, 5 voxel models and 4 original item icons.")


if __name__ == "__main__":
    main()
