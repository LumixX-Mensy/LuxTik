#!/usr/bin/env python3
"""Makes LuxTik's small updates: what changed between an older signed APK and a newer one.

    luxtik-update.py NEW.apk OUTPUT-FOLDER OLD.apk [OLD.apk ...]

One file for each older APK, so a phone goes straight from whatever version it has to the newest.
UpdatePack.java describes the format and puts the new APK together again on the phone. Every file
is read back here the same way and compared before it is kept.
"""
import hashlib
import io
import os
import re
import struct
import sys
import zipfile
import zlib

MAGIC = b"LUXTIK-UPDATE-1\n"
COPY, TAKE, ADD = 1, 2, 3


def layout(data):
    """Where the signing block and the list of files start, and the list's entries by name."""
    end = data.rfind(b"PK\x05\x06")
    count, size, start = struct.unpack_from("<HII", data, end + 10)
    signature = start
    if data[start - 16:start] == b"APK Sig Block 42":
        signature = start - 8 - struct.unpack_from("<Q", data, start - 24)[0]
    entries, at = [], start
    for _ in range(count):
        if data[at:at + 4] != b"PK\x01\x02":
            raise SystemExit("the list of files is damaged")
        crc, packed, raw, name, extra, comment = struct.unpack_from("<IIIHHH", data, at + 16)
        length = 46 + name + extra + comment
        local = struct.unpack_from("<I", data, at + 42)[0]
        entries.append((bytes(data[at + 46:at + 46 + name]), at, length, local, packed, crc, raw))
        at += length
    return signature, start, entries, end


def body(data, entry):
    """Where an entry's packed bytes start."""
    name, extra = struct.unpack_from("<HH", data, entry[3] + 26)
    return entry[3] + 30 + name + extra


def identity(data):
    return hashlib.sha256(data[layout(data)[0]:]).digest()


class Steps:
    def __init__(self):
        self.steps = []

    def copy(self, at, length):
        last = self.steps[-1] if self.steps else None
        if length <= 0:
            return
        if last and last[0] == COPY and last[1] + last[2] == at:
            last[2] += length
        else:
            self.steps.append([COPY, at, length])

    def take(self, data):
        if not data:
            return
        if self.steps and self.steps[-1][0] == TAKE:
            self.steps[-1][1] += data
        else:
            self.steps.append([TAKE, bytearray(data)])

    def add(self, at, difference):
        last = self.steps[-1] if self.steps else None
        if last and last[0] == ADD and last[1] + len(last[2]) == at:
            last[2] += difference
        else:
            self.steps.append([ADD, at, bytearray(difference)])


def shifted(new, old):
    return bytes((a - b) & 255 for a, b in zip(new, old))


def stored(steps, old, start, length, new):
    """A changed entry that isn't packed, such as the resource table: what still matches is copied."""
    window, at, size = 64, 0, len(new)
    here = 0
    while at < size:
        needle = new[at:at + window]
        found = -1
        if len(needle) == window:
            if old[start + here:start + here + window] == needle and here + window <= length:
                found = here
            else:
                low = max(0, here - 4_000_000)
                found = old.find(needle, start + low, start + min(length, here + 4_000_000))
                found = found - start if found >= 0 else -1
        if found < 0:
            steps.take(new[at:at + window])
            at += window
            here += window
            continue
        same, step = window, 65536
        while step:
            if (at + same + step <= size and found + same + step <= length
                    and new[at + same:at + same + step] == old[start + found + same:start + found + same + step]):
                same += step
            else:
                step //= 2
        steps.copy(start + found, same)
        at += same
        here = found + same


def difference(old, new):
    old_signature, old_list, old_entries, _ = layout(old)
    signature, start, entries, _ = layout(new)
    by_name = {entry[0]: entry for entry in old_entries}
    steps = Steps()
    at = 0
    for entry in sorted(entries, key=lambda item: item[3]):
        name, _, _, local, packed, crc, raw = entry
        steps.take(new[at:local])
        data = body(new, entry)
        before = by_name.get(name)
        if before is None:
            steps.take(new[local:data + packed])
        else:
            was = body(old, before)
            head = new[local:data]
            if old[before[3]:was] == head:
                steps.copy(before[3], len(head))
            else:
                steps.take(head)
            if before[4] == packed and old[was:was + packed] == new[data:data + packed]:
                steps.copy(was, packed)
            elif packed == raw and before[4] == before[6]:
                stored(steps, old, was, before[4], new[data:data + packed])
            else:
                steps.take(new[data:data + packed])
        at = data + packed
    # What lies between the last file and the list: padding and the new signature.
    steps.take(new[at:start])
    for name, where, length, *_ in entries:
        before = by_name.get(name)
        if before is not None and before[2] == length:
            steps.add(before[1], shifted(new[where:where + length], old[before[1]:before[1] + length]))
        else:
            steps.take(new[where:where + length])
        at = where + length
    steps.take(new[at:])
    return steps.steps


def write(old, new, steps):
    packer = zlib.compressobj(9)
    out = io.BytesIO()
    out.write(MAGIC)
    out.write(packer.compress(struct.pack(">Q", len(old)) + identity(old)))
    out.write(packer.compress(struct.pack(">Q", len(new)) + hashlib.sha256(new).digest()))
    out.write(packer.compress(struct.pack(">I", len(steps))))
    for step in steps:
        if step[0] == COPY:
            out.write(packer.compress(struct.pack(">BQQ", COPY, step[1], step[2])))
        elif step[0] == TAKE:
            out.write(packer.compress(struct.pack(">BQ", TAKE, len(step[1]))))
            out.write(packer.compress(step[1]))
        else:
            out.write(packer.compress(struct.pack(">BQQ", ADD, step[1], len(step[2]))))
            out.write(packer.compress(step[2]))
    out.write(packer.flush())
    return out.getvalue()


def rebuild(old, update):
    data = zlib.decompress(update[len(MAGIC):])
    count = struct.unpack_from(">I", data, 80)[0]
    digest, at, size = hashlib.sha256(), 84, 0
    for _ in range(count):
        kind = data[at]
        if kind == TAKE:
            length = struct.unpack_from(">Q", data, at + 1)[0]
            piece = data[at + 9:at + 9 + length]
            at += 9 + length
        else:
            start, length = struct.unpack_from(">QQ", data, at + 1)
            piece = old[start:start + length]
            at += 17
            if kind == ADD:
                piece = bytes((a + b) & 255 for a, b in zip(piece, data[at:at + length]))
                at += length
        digest.update(piece)
        size += len(piece)
    if at != len(data):
        raise SystemExit("the update has bytes left over")
    return size, digest.digest()


def version(path):
    found = re.fullmatch(r"LuxTik-(\d+(?:\.\d+)+(?:-[0-9A-Za-z.]+)?)\.apk", os.path.basename(path))
    if not found:
        raise SystemExit(f"{path}: the name must be LuxTik-<version>.apk")
    return found.group(1)


def main():
    if len(sys.argv) < 4:
        raise SystemExit(__doc__)
    newest, folder, older = sys.argv[1], sys.argv[2], sys.argv[3:]
    os.makedirs(folder, exist_ok=True)
    with open(newest, "rb") as file:
        new = file.read()
    if zipfile.ZipFile(io.BytesIO(new)).testzip() is not None:
        raise SystemExit(f"{newest} is damaged")
    for path in older:
        with open(path, "rb") as file:
            old = file.read()
        steps = difference(old, new)
        update = write(old, new, steps)
        if rebuild(old, update) != (len(new), hashlib.sha256(new).digest()):
            raise SystemExit(f"{path}: the update doesn't give the new APK")
        name = f"LuxTik-{version(newest)}-from-{identity(old).hex()[:16]}.update"
        with open(os.path.join(folder, name), "wb") as file:
            file.write(update)
        print(f"{version(path)} -> {version(newest)}: {name}, {len(update) / 1e6:.1f} MB "
              f"of {len(new) / 1e6:.0f}, {len(steps)} steps")


if __name__ == "__main__":
    main()
