package io.github.iamwilmar.mhriseport;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
final class SteamSaveDefaults {
    private static final int ARRAY = -1;
    private static final int BOOL = 2;
    private static final int CLASS = 17;
    private static final int S32 = 7;
    private static final int S64 = 9;
    private static final int SAVE_FILE_DETAIL = -2048326463;
    private static final int STRING = 15;
    private static final int STRUCT = 16;
    private static final int U32 = 8;
    private static final int U8 = 4;
    private static final int VERSION = -284118696;
    private static final int SYSTEM_MARKER = -492574056;
    private static final int[] SYSTEM_ORDER = {SYSTEM_MARKER, -1328910135, -1858155544, 1688090879, 186251099, 1298434004, 1510267897, -2120912410};
    private static final int SLOT_MARKER = -688622995;
    static final int[] SLOT_ORDER = {SLOT_MARKER, 321030202, -1664337122, -1379895882, 551097980, -1820223963, -2062374028, 1430074296, 1748258601, -1307406007, -1328910135, -1475200826, -1153229962, 506624381, 895257679, -1938836282, -443566391, 526463636, -218405222, -400194021, 896476939, -277337985, -169863004, -814985071, -2114139916, -1424977768, -603917220, -575086540, 1143192609, 1510267897, 374156913, 1373427451, -1178509873, -1429587741, 581480482, 1034271198, -1575091795, 59175837, -705094584};

    private SteamSaveDefaults() {
    }

    static List<SaveData.Root> add(List<SaveData.Root> list) {
        ArrayList arrayList = new ArrayList(list);
        if (has(arrayList, SYSTEM_MARKER)) {
            copyForEdit(arrayList, 186251099, 0);
            copyForEdit(arrayList, 1298434004, 0);
            loadInfo(arrayList);
            dlc(arrayList);
            upsert(arrayList, versionChecker());
            upsert(arrayList, systemOptions());
            upsert(arrayList, keyConfig());
            return reorder(arrayList, SYSTEM_ORDER);
        }
        if (!has(arrayList, SLOT_MARKER)) {
            return arrayList;
        }
        copyForEdit(arrayList, 896476939, 0);
        copyForEdit(arrayList, 321030202, 218177100);
        consistencyId(arrayList);
        telemetry(arrayList);
        upsert(arrayList, externalQuests());
        upsert(arrayList, characterOptions());
        return reorder(arrayList, SLOT_ORDER);
    }

    // Clone only the classes whose field lists this patch edits; large packed arrays stay shared and avoid another save-sized allocation.
    private static void copyForEdit(ArrayList<SaveData.Root> list, int hash, int nestedHash) {
        for (int i = 0; i < list.size(); i++) {
            SaveData.Root root = list.get(i);
            if (root.hash != hash || root.cls == null) continue;
            SaveData.Cls copy = new SaveData.Cls();
            copy.hash = root.cls.hash;
            for (SaveData.Field field : root.cls.fields) {
                Object value = field.value;
                if (field.hash == nestedHash && value instanceof SaveData.Cls) {
                    SaveData.Cls nested = (SaveData.Cls) value;
                    SaveData.Cls nestedCopy = new SaveData.Cls();
                    nestedCopy.hash = nested.hash;
                    for (SaveData.Field nestedField : nested.fields)
                        nestedCopy.fields.add(new SaveData.Field(nestedField.hash, nestedField.type, nestedField.value));
                    value = nestedCopy;
                }
                copy.fields.add(new SaveData.Field(field.hash, field.type, value));
            }
            list.set(i, new SaveData.Root(root.hash, copy));
            return;
        }
    }

    private static void loadInfo(List<SaveData.Root> list) {
        SaveData.Cls pVar = top(list, 186251099, -425288054);
        if (pVar != null) {
            beforeVersion(pVar, array(-1147010682, 4, 1, STRUCT));
        }
    }

    private static void dlc(List<SaveData.Root> list) {
        SaveData.Cls pVar = top(list, 1298434004, -1599716323);
        if (pVar == null) {
            return;
        }
        SaveData.Field field = field(pVar, 940683293);
        SaveData.Field field2 = field != null ? new SaveData.Field(173069020, field.type, field.value) : classField(173069020, cls(-38747545, array(1747561142, 8, 4, 0)));
        ArrayList arrayList = new ArrayList();
        int[] iArr = {532787635, 940683293, 1326609224, VERSION};
        for (int i = 0; i < 4; i++) {
            SaveData.Field field3 = field(pVar, iArr[i]);
            if (field3 != null) {
                arrayList.add(field3);
            }
        }
        SaveData.Field field4 = arrayList.isEmpty() ? null : (SaveData.Field) arrayList.remove(arrayList.size() - 1);
        arrayList.add(Math.min(2, arrayList.size()), field2);
        if (field4 != null) {
            arrayList.add(field4);
        }
        pVar.fields = arrayList;
    }

    private static SaveData.Root versionChecker() {
        return root(1688090879, cls(-207100252, u32(VERSION, 827392000)));
    }

    private static SaveData.Root systemOptions() {
        return root(1510267897, cls(1621054839, array(2071636360, 7, 4, 5), s32(1725483088, 50), s32(633666126, 0), s32(1699138525, 50), s32(2120762650, 0), bool(1914071083, true), bool(-1348342279, false), u32(VERSION, 1001)));
    }

    private static SaveData.Root keyConfig() {
        return root(-2120912410, cls(-701293772, classField(77311945, cls(494808557, classField(1295471348, cls(220933389, classArray(1295471348))), classField(1939894577, cls(866998998, string(-1124680653, "Default"), classArray(1988125215))))), classField(1686252127, cls(-1084947182, classArray(-429498540), classArray(-1859258462), classArray(1939894577))), classField(-1791156357, cls(281088460, classArray(-1181164992))), u32(VERSION, 1004)));
    }

    private static void consistencyId(List<SaveData.Root> list) {
        byte[] bArr = new byte[STRUCT];
        SaveData.Cls pVar = top(list, 895257679, -1351702973);
        SaveData.Field field = pVar == null ? null : field(pVar, 177602818);
        if (field != null && (field.value instanceof SaveData.Val) && ((SaveData.Val) field.value).data.length == STRUCT) {
            bArr = (byte[]) ((SaveData.Val) field.value).data.clone();
        }
        SaveData.Cls pVar2 = top(list, 896476939, 1466364683);
        if (pVar2 != null) {
            beforeVersion(pVar2, new SaveData.Field(-468729651, STRUCT, new SaveData.Val(bArr)));
        }
    }

    private static void telemetry(List<SaveData.Root> list) {
        SaveData.Cls pVar = top(list, 321030202, -1955840548);
        SaveData.Field field = pVar == null ? null : field(pVar, 218177100);
        if (field != null && (field.value instanceof SaveData.Cls) && ((SaveData.Cls) field.value).hash == -1791884252) {
            SaveData.Cls cls = (SaveData.Cls) field.value;
            int[] iArr = {-14092813, -2051573158, 1346076353, 1770710114};
            for (int i = 0; i < 4; i++) {
                pushMissing(cls, classArray(iArr[i]));
            }
            pushMissing(cls, s64(1847796037));
            int[] iArr2 = {171314934, -881186464, 1177016617};
            for (int i2 = 0; i2 < 3; i2++) {
                pushMissing(cls, classArray(iArr2[i2]));
            }
            pushMissing(cls, s64(1678439576));
        }
    }

    private static SaveData.Root externalQuests() {
        return root(-1153229962, cls(-275491731, array(21863832, 2, 1, 100), array(1124051442, 2, 1, 100), array(649886794, 2, 1, 100), array(-1168359873, 9, 8, 100), u32(VERSION, 1)));
    }

    private static SaveData.Root characterOptions() {
        return root(1510267897, cls(-686139971, array(-185268722, 7, 4, 2), array(-482677160, 7, 4, 11), array(1131491550, 7, 4, 7), u32(VERSION, 1000)));
    }

    static List<SaveData.Root> reorder(List<SaveData.Root> list, int[] iArr) {
        SaveData.Root root;
        ArrayList arrayList = new ArrayList(list);
        ArrayList arrayList2 = new ArrayList();
        for (int i : iArr) {
            Iterator it = arrayList.iterator();
            while (it.hasNext()) {
                SaveData.Root root2 = (SaveData.Root) it.next();
                if (root2.hash == i) {
                    arrayList2.add(root2);
                    it.remove();
                    break;
                }
            }
        }
        arrayList2.addAll(arrayList);
        Iterator it2 = arrayList2.iterator();
        while (true) {
            if (!it2.hasNext()) {
                root = null;
                break;
            }
            root = (SaveData.Root) it2.next();
            if (root.hash == SAVE_FILE_DETAIL) {
                it2.remove();
                break;
            }
        }
        if (root != null) {
            arrayList2.add(root);
        }
        return arrayList2;
    }

    private static boolean has(List<SaveData.Root> list, int i) {
        Iterator<SaveData.Root> it = list.iterator();
        while (it.hasNext()) {
            if (it.next().hash == i) {
                return true;
            }
        }
        return false;
    }

    private static SaveData.Cls top(List<SaveData.Root> list, int i, int i2) {
        for (SaveData.Root root : list) {
            if (root.hash == i && root.cls.hash == i2) {
                return root.cls;
            }
        }
        return null;
    }

    private static SaveData.Field field(SaveData.Cls cls, int i) {
        for (SaveData.Field field : cls.fields) {
            if (field.hash == i) {
                return field;
            }
        }
        return null;
    }

    private static void upsert(List<SaveData.Root> list, SaveData.Root root) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).hash == root.hash) {
                list.set(i, root);
                return;
            }
        }
        list.add(root);
    }

    private static void beforeVersion(SaveData.Cls cls, SaveData.Field field) {
        if (field(cls, field.hash) != null) {
            return;
        }
        int size = cls.fields.size();
        for (int i = 0; i < cls.fields.size(); i++) {
            if (cls.fields.get(i).hash == VERSION) {
                size = i;
                break;
            }
        }
        cls.fields.add(size, field);
    }

    private static void pushMissing(SaveData.Cls cls, SaveData.Field field) {
        if (field(cls, field.hash) == null) {
            cls.fields.add(field);
        }
    }

    private static SaveData.Root root(int i, SaveData.Cls cls) {
        return new SaveData.Root(i, cls);
    }

    private static SaveData.Cls cls(int i, SaveData.Field... fieldArr) {
        SaveData.Cls cls = new SaveData.Cls();
        cls.hash = i;
        for (SaveData.Field field : fieldArr) {
            cls.fields.add(field);
        }
        return cls;
    }

    private static SaveData.Field classField(int i, SaveData.Cls cls) {
        return new SaveData.Field(i, CLASS, cls);
    }

    private static SaveData.Field array(int i, int i2, int i3, int i4) {
        SaveData.Arr arr = new SaveData.Arr();
        arr.memberType = i2;
        arr.memberSize = i3;
        arr.count = i4;
        arr.packed = new byte[i4 * i3];
        return new SaveData.Field(i, -1, arr);
    }

    private static SaveData.Field classArray(int i) {
        SaveData.Arr arr = new SaveData.Arr();
        arr.memberType = CLASS;
        arr.memberSize = 8;
        arr.kind = 1;
        return new SaveData.Field(i, -1, arr);
    }

    private static SaveData.Field scalar(int i, int i2, byte[] bArr) {
        return new SaveData.Field(i, i2, new SaveData.Val(bArr));
    }

    private static SaveData.Field u32(int i, int i2) {
        return scalar(i, 8, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(i2).array());
    }

    private static SaveData.Field s32(int i, int i2) {
        return scalar(i, 7, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(i2).array());
    }

    private static SaveData.Field s64(int i) {
        return scalar(i, 9, new byte[8]);
    }

    private static SaveData.Field bool(int i, boolean z) {
        return scalar(i, 2, new byte[]{z ? (byte) 1 : (byte) 0});
    }

    private static SaveData.Field string(int i, String str) {
        return new SaveData.Field(i, STRING, new SaveData.Str(str.getBytes(StandardCharsets.UTF_16LE)));
    }
}
