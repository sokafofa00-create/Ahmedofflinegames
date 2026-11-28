#!/usr/bin/env python3
"""أداة استبدال نصوص جماعي: تستبدل name1 بـ name2 في أسماء الملفات والمحتوى.
الوضع الافتراضي معاينة فقط. التنفيذ الفعلي بالخيار --apply."""
import argparse
import json
import os
import re
import sys
from pathlib import Path

TOOL_DIR = Path(__file__).resolve().parent
DEFAULT_ROOT = TOOL_DIR.parent
SKIP_DIRS = {".git", "node_modules", ".venv", "__pycache__"}


def make_replacer(name1, name2):
    pattern = re.compile(re.escape(name1), re.IGNORECASE)

    def repl(m):
        s = m.group(0)
        if s.isupper():
            return name2.upper()
        if s.islower():
            return name2.lower()
        if s[0].isupper() and s[1:].islower():
            return name2.capitalize()
        return name2  # شكل مختلط: القيمة كما في الإعدادات

    return pattern, repl


def is_excluded(path, root, extra):
    resolved = path.resolve()
    if resolved == TOOL_DIR or TOOL_DIR in resolved.parents:
        return True
    try:
        rel = resolved.relative_to(root.resolve())
    except ValueError:
        return True
    if any(part in SKIP_DIRS for part in rel.parts):
        return True
    rel_posix = rel.as_posix()
    for ex in extra:
        ex = ex.strip("/")
        if ex in rel.parts or rel_posix.startswith(ex):
            return True
    return False


def main():
    p = argparse.ArgumentParser(description="استبدال name1 بـ name2 في المستودع")
    p.add_argument("--root", default=str(DEFAULT_ROOT), help="مجلد المستودع (الافتراضي: مجلد الأب للأداة)")
    p.add_argument("--name1", help="النص المراد استبداله (يتجاوز config.json)")
    p.add_argument("--name2", help="النص البديل (يتجاوز config.json)")
    p.add_argument("--no-content", action="store_true", help="الأسماء فقط")
    p.add_argument("--no-names", action="store_true", help="المحتوى فقط")
    p.add_argument("--ext", nargs="*", help="حصر الامتدادات مثل .py .md")
    p.add_argument("--exclude", nargs="*", default=[], help="مسارات إضافية للاستثناء")
    p.add_argument("--apply", action="store_true", help="تنفيذ فعلي (بدونه معاينة)")
    a = p.parse_args()

    cfg = json.loads((TOOL_DIR / "config.json").read_text(encoding="utf-8"))
    name1 = a.name1 or cfg["name1"]
    name2 = a.name2 or cfg["name2"]
    if not name1:
        sys.exit("name1 فارغ")
    if name1 == name2:
        sys.exit("name1 يساوي name2، لا يوجد شيء للتغيير")

    root = Path(a.root)
    if not root.is_dir():
        sys.exit(f"المسار غير موجود: {root}")
    pattern, repl = make_replacer(name1, name2)
    exts = {e.lower() if e.startswith(".") else "." + e.lower() for e in (a.ext or [])}

    files_changed = total_changes = renamed = warnings = 0
    print(f"[{'تنفيذ' if a.apply else 'معاينة'}] {name1} -> {name2}  |  {root.resolve()}\n")

    # 1) المحتوى
    if not a.no_content:
        for dp, dns, fns in os.walk(root):
            dns[:] = [d for d in dns if not is_excluded(Path(dp) / d, root, a.exclude)]
            for fn in fns:
                f = Path(dp) / fn
                if f.is_symlink() or is_excluded(f, root, a.exclude):
                    continue
                if exts and f.suffix.lower() not in exts:
                    continue
                try:
                    text = f.read_bytes().decode("utf-8")
                except (UnicodeDecodeError, OSError):
                    continue  # ملف ثنائي أو غير مقروء
                new_text, n = pattern.subn(repl, text)
                if n:
                    print(f"[محتوى] {f}  ({n} تغيير)")
                    files_changed += 1
                    total_changes += n
                    if a.apply:
                        f.write_bytes(new_text.encode("utf-8"))  # يحافظ على LF/CRLF

    # 2) الأسماء (من الأعمق للأعلى)
    if not a.no_names:
        for dp, dns, fns in os.walk(root, topdown=False):
            if Path(dp).resolve() != root.resolve() and is_excluded(Path(dp), root, a.exclude):
                continue
            for name in fns + dns:
                if not pattern.search(name):
                    continue
                src = Path(dp) / name
                if is_excluded(src, root, a.exclude):
                    continue
                dst = Path(dp) / pattern.sub(repl, name)
                if dst.exists():
                    print(f"[تحذير] تعارض، تم التخطي: {src} -> {dst}")
                    warnings += 1
                    continue
                print(f"[اسم] {src} -> {dst}")
                renamed += 1
                if a.apply:
                    src.rename(dst)

    print("\n--- الملخص ---")
    print(f"ملفات تم تعديل محتواها: {files_changed}")
    print(f"إجمالي التغييرات في المحتوى: {total_changes}")
    print(f"أسماء معاد تسميتها: {renamed}")
    print(f"تحذيرات: {warnings}")
    if not a.apply:
        print("\nهذه معاينة فقط. أضف --apply للتنفيذ.")


if __name__ == "__main__":
    main()
