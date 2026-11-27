#!/usr/bin/env python3
"""Print class/method descriptors from a .dex file (no SDK tools required)."""
import struct
import sys


class Dex:
    def __init__(self, path):
        self.data = open(path, "rb").read()
        (self.string_ids_size, self.string_ids_off,
         self.type_ids_size, self.type_ids_off,
         self.proto_ids_size, self.proto_ids_off,
         self.field_ids_size, self.field_ids_off,
         self.method_ids_size, self.method_ids_off,
         self.class_defs_size, self.class_defs_off) = struct.unpack_from("<12I", self.data, 56)

    def string(self, idx):
        off = struct.unpack_from("<I", self.data, self.string_ids_off + idx * 4)[0]
        # uleb128 utf16 length, then NUL-terminated MUTF-8
        p = off
        while True:
            b = self.data[p]
            p += 1
            if b < 0x80:
                break
        end = self.data.index(b"\x00", p)
        return self.data[p:end].decode("utf-8", "replace")

    def type(self, idx):
        return self.string(struct.unpack_from("<I", self.data, self.type_ids_off + idx * 4)[0])

    def type_list(self, off):
        if off == 0:
            return []
        size = struct.unpack_from("<I", self.data, off)[0]
        return [self.type(struct.unpack_from("<H", self.data, off + 4 + i * 2)[0])
                for i in range(size)]

    def proto(self, idx):
        base = self.proto_ids_off + idx * 12
        _shorty, ret, params_off = struct.unpack_from("<3I", self.data, base)
        return self.type(ret), self.type_list(params_off)

    def method(self, idx):
        base = self.method_ids_off + idx * 8
        cls, proto_idx, name_idx = struct.unpack_from("<2H", self.data, base) + (None,)
        cls, proto_idx, name_idx = struct.unpack_from("<HHI", self.data, base)
        ret, params = self.proto(proto_idx)
        return self.type(cls), self.string(name_idx), ret, params

    @staticmethod
    def uleb(data, p):
        result = shift = 0
        while True:
            b = data[p]
            p += 1
            result |= (b & 0x7f) << shift
            if b < 0x80:
                return result, p
            shift += 7

    def class_data(self, off):
        d = self.data
        p = off
        sf, p = self.uleb(d, p)
        inf, p = self.uleb(d, p)
        dm, p = self.uleb(d, p)
        vm, p = self.uleb(d, p)
        for _ in range(sf + inf):
            _, p = self.uleb(d, p)
            _, p = self.uleb(d, p)
        methods = []
        for _count, kind in ((dm, "direct"), (vm, "virtual")):
            idx = 0
            for _ in range(_count):
                diff, p = self.uleb(d, p)
                idx += diff
                _access, p = self.uleb(d, p)
                _code, p = self.uleb(d, p)
                methods.append((kind, idx))
        return methods

    def classes(self):
        for i in range(self.class_defs_size):
            base = self.class_defs_off + i * 32
            class_idx, _acc, _sup, _if, _src, _ann, data_off, _sv = struct.unpack_from("<8I", self.data, base)
            name = self.type(class_idx)
            yield name, data_off

    def dump(self, pattern):
        pat = pattern.lower()
        for name, data_off in self.classes():
            if pat not in name.lower():
                continue
            print("CLASS", name)
            if data_off == 0:
                continue
            for kind, midx in self.class_data(data_off):
                cls, mname, ret, params = self.method(midx)
                print("  %-8s %s(%s)%s" % (kind, mname, "".join(params), ret))
            print()


if __name__ == "__main__":
    dex = Dex(sys.argv[1])
    for pattern in sys.argv[2:]:
        dex.dump(pattern)
