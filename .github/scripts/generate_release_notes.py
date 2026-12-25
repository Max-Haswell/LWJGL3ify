#!/usr/bin/env python3
"""Generate Russian release notes in Markdown table format for LWJGL3ify GitHub Releases.

Every individual change is emitted on its own numbered row in `## Внесённые изменения`.
"""

import json
import pathlib
import re
import subprocess
import sys


REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
OVERRIDE_FILE = REPO_ROOT / ".github" / "release_notes_ru.json"

# Explicit Russian descriptions for specific commits (prefix match on full SHA).
# Each entry may be a single string or a list of separate change strings.
COMMIT_DESCRIPTIONS_RU = {
    "f4815ae3e4b7555541f0dca4b5a315c25d1966d2": [
        "Исправлена работа оконной подсистемы Display и обработка событий SDL3/LWJGL3",
        "Исправлена потокобезопасность и обработка ввода клавиатуры и мыши (Keyboard, Mouse, EventQueue)",
        "Исправлена работа с контекстом OpenGL, возможностями GPU и синхронизацией GL-контекста",
        "Исправлена инициализация и освобождение ресурсов контекста OpenAL",
        "Исправлены ошибки в MappedObjectTransformer, MappedHelper и CacheLineSize для mapped-объектов",
        "Исправлена загрузка и сшивка текстур в текстурном атласе и расчёт mipmap",
        "Исправлена обработка текстового ввода, табличек, книг и буфера обмена",
        "Исправлена совместимость с SecurityManager и доступом к полям на Java 27",
        "Исправлена работа заглушки релаунчера (RelauncherStubMain, GraphicalConsole) и поиска Java",
        "Исправлены ошибки в RFB-трансформерах и early-миксинах для Forge 1.7.10",
    ],
}

# Exact subject-to-Russian mappings (string or list of separate change strings)
EXACT_SUBJECT_RU = {
    "Fix verified bugs across LWJGL3/SDL3, input, mapped objects, relauncher, and RFB transformers": [
        "Исправлена работа оконной подсистемы Display и обработка событий SDL3/LWJGL3",
        "Исправлена потокобезопасность и обработка ввода клавиатуры и мыши (Keyboard, Mouse, EventQueue)",
        "Исправлена работа с контекстом OpenGL, возможностями GPU и синхронизацией GL-контекста",
        "Исправлена инициализация и освобождение ресурсов контекста OpenAL",
        "Исправлены ошибки в MappedObjectTransformer, MappedHelper и CacheLineSize для mapped-объектов",
        "Исправлена загрузка и сшивка текстур в текстурном атласе и расчёт mipmap",
        "Исправлена обработка текстового ввода, табличек, книг и буфера обмена",
        "Исправлена совместимость с SecurityManager и доступом к полям на Java 27",
        "Исправлена работа заглушки релаунчера (RelauncherStubMain, GraphicalConsole) и поиска Java",
        "Исправлены ошибки в RFB-трансформерах и early-миксинах для Forge 1.7.10",
    ],
}

CONVENTIONAL_PREFIX_RU = {
    "feat": "Добавлено",
    "feature": "Добавлено",
    "fix": "Исправление",
    "bugfix": "Исправление",
    "hotfix": "Срочное исправление",
    "perf": "Оптимизация",
    "refactor": "Рефакторинг",
    "docs": "Документация",
    "doc": "Документация",
    "build": "Сборка",
    "ci": "CI",
    "chore": "Технические изменения",
    "style": "Форматирование",
    "test": "Тесты",
    "revert": "Откат изменений",
}

# Multi-word English phrases translated first (case-insensitive)
PHRASE_TRANSLATIONS_RU = [
    ("build and release", "сборка и публикация релизов"),
    ("build and test", "сборка и тестирование"),
    ("release notes", "описание релизов"),
    ("release title", "заголовок релиза"),
    ("release titles", "заголовки релизов"),
    ("release assets", "файлы релиза"),
    ("release automation", "автоматизация релизов"),
    ("release workflows", "процессов публикации релизов"),
    ("release workflow", "процесса публикации релизов"),
    ("java 27", "Java 27"),
    ("java 26", "Java 26"),
    ("java 25", "Java 25"),
    ("java 24", "Java 24"),
    ("java 23", "Java 23"),
    ("java 21", "Java 21"),
    ("java 17", "Java 17"),
    ("relauncher stub", "заглушки релаунчера"),
    ("relauncher config", "конфигурации релаунчера"),
    ("relauncher ui", "интерфейса релаунчера"),
    ("mapped objects", "mapped-объектах"),
    ("mapped object", "mapped-объекта"),
    ("texture atlas", "текстурном атласе"),
    ("text input", "текстового ввода"),
    ("key events", "событий клавиатуры"),
    ("mouse input", "ввода мыши"),
    ("openal context", "контекста OpenAL"),
    ("opengl context", "контекста OpenGL"),
    ("gl context", "GL-контекста"),
    ("main thread", "главном потоке"),
    ("security manager", "SecurityManager"),
    ("access controller", "AccessController"),
    ("process handle", "ProcessHandle"),
    ("retrofutura bootstrap", "RetroFuturaBootstrap"),
    ("minecraft forge", "Minecraft Forge"),
    ("liteloader stub", "заглушки LiteLoader"),
    ("forge patches", "forgePatches"),
    ("display window", "окна Display"),
    ("cursor icon", "иконки курсора"),
    ("byte order", "порядка байтов"),
    ("cache line", "строки кэша"),
    ("null checks", "проверок на null"),
    ("null check", "проверки на null"),
    ("race conditions", "состояний гонки"),
    ("race condition", "состояния гонки"),
    ("memory leaks", "утечек памяти"),
    ("memory leak", "утечки памяти"),
    ("exit code", "кода выхода"),
    ("error handling", "обработки ошибок"),
    ("thread safety", "потокобезопасности"),
    ("backward compatibility", "обратной совместимости"),
    ("backwards compatibility", "обратной совместимости"),
    ("github release", "GitHub Release"),
    ("github actions", "GitHub Actions"),
    ("github workflows", "процессов GitHub Actions"),
    ("java installations", "установок Java"),
    ("ssl certificates", "SSL-сертификатов"),
    ("progress bar", "индикатора прогресса"),
    ("class loader", "загрузчика классов"),
    ("in favor of", "вместо"),
    ("instead of", "вместо"),
    ("due to", "из-за"),
    ("as well as", "а также"),
    ("on startup", "при запуске"),
    ("for client and server", "для клиента и сервера"),
    ("client and server", "клиента и сервера"),
    ("in keyboard queue", "в очереди клавиатуры"),
    ("keyboard queue", "очереди клавиатуры"),
    ("and fix", "и исправление"),
    ("to ", "до "),
]

# Leading English verb -> Russian action noun phrase
LEADING_ACTION_RU = {
    "fix": "Исправление",
    "fixed": "Исправлено",
    "fixes": "Исправление",
    "add": "Добавлено",
    "added": "Добавлено",
    "update": "Обновление",
    "updated": "Обновлено",
    "improve": "Улучшение",
    "improved": "Улучшено",
    "polish": "Доработка",
    "polished": "Доработано",
    "remove": "Удаление",
    "removed": "Удалено",
    "delete": "Удаление",
    "drop": "Удаление",
    "replace": "Замена",
    "replaced": "Заменено",
    "refactor": "Рефакторинг",
    "support": "Поддержка",
    "configure": "Настройка",
    "enable": "Включение",
    "disable": "Отключение",
    "handle": "Обработка",
    "guard": "Защита",
    "prevent": "Предотвращение",
    "avoid": "Устранение",
    "ensure": "Обеспечение",
    "allow": "Разрешено",
    "skip": "Пропуск",
    "restore": "Восстановление",
    "bump": "Обновление",
    "resolve": "Устранение",
    "migrate": "Миграция",
    "switch": "Переключение",
    "move": "Перенос",
    "merge": "Объединение",
    "revert": "Откат",
    "format": "Форматирование",
    "cleanup": "Очистка",
    "clean": "Очистка",
    "harden": "Усиление защиты",
    "patch": "Исправление",
}

# English nouns/terms -> natural Russian forms in commit summaries
TERM_RU = {
    "bug": "ошибок",
    "bugs": "ошибок",
    "issue": "проблем",
    "issues": "проблем",
    "error": "ошибок",
    "errors": "ошибок",
    "crash": "вылетов",
    "crashes": "вылетов",
    "warning": "предупреждений",
    "warnings": "предупреждений",
    "feature": "функций",
    "features": "функций",
    "change": "изменений",
    "changes": "изменений",
    "compat": "совместимости",
    "compatibility": "совместимости",
    "performance": "производительности",
    "memory": "памяти",
    "leak": "утечки",
    "leaks": "утечек",
    "thread": "потоков",
    "threads": "потоков",
    "threading": "многопоточности",
    "context": "контекста",
    "contexts": "контекстов",
    "window": "окна",
    "display": "экрана",
    "input": "ввода",
    "keyboard": "клавиатуры",
    "mouse": "мыши",
    "cursor": "курсора",
    "audio": "звука",
    "sound": "звука",
    "openal": "OpenAL",
    "opengl": "OpenGL",
    "lwjgl": "LWJGL",
    "lwjgl3": "LWJGL3",
    "sdl": "SDL",
    "sdl3": "SDL3",
    "relauncher": "релаунчера",
    "launcher": "лаунчера",
    "downloader": "загрузчика",
    "download": "загрузки",
    "downloads": "загрузок",
    "server": "сервера",
    "client": "клиента",
    "mixin": "миксина",
    "mixins": "миксинов",
    "transformer": "трансформера",
    "transformers": "трансформеров",
    "stitcher": "сшивателя текстур",
    "texture": "текстур",
    "textures": "текстур",
    "atlas": "атласа",
    "icon": "иконки",
    "icons": "иконок",
    "buffer": "буфера",
    "buffers": "буферов",
    "stream": "потока",
    "streams": "потоков",
    "file": "файла",
    "files": "файлов",
    "path": "пути",
    "paths": "путей",
    "dir": "каталога",
    "directory": "каталога",
    "config": "конфигурации",
    "configs": "конфигураций",
    "logging": "логирования",
    "log": "лога",
    "logs": "логов",
    "console": "консоли",
    "dialog": "диалога",
    "gui": "интерфейса",
    "ui": "интерфейса",
    "text": "текста",
    "sign": "таблички",
    "book": "книги",
    "clipboard": "буфера обмена",
    "enum": "перечисления",
    "enums": "перечислений",
    "image": "изображения",
    "png": "PNG",
    "rfb": "RFB",
    "forge": "Forge",
    "minecraft": "Minecraft",
    "gradle": "Gradle",
    "jdk": "JDK",
    "jvm": "JVM",
    "jar": "JAR",
    "jars": "JAR-файлов",
    "manifest": "манифеста",
    "metadata": "метаданных",
    "workflow": "процесса CI",
    "workflows": "процессов CI",
    "artifact": "артефакта",
    "artifacts": "артефактов",
    "release": "релиза",
    "releases": "релизов",
    "relaunch": "перезапуска",
    "class": "класса",
    "classes": "классов",
    "method": "метода",
    "methods": "методов",
    "field": "поля",
    "fields": "полей",
    "hotswap": "hotswap",
    "natives": "нативных библиотек",
    "native": "нативных компонентов",
    "library": "библиотеки",
    "libraries": "библиотек",
    "certificate": "сертификатов",
    "certificates": "сертификатов",
    "registry": "реестра",
    "windows": "Windows",
    "linux": "Linux",
    "macos": "macOS",
    "mac": "macOS",
    "java": "Java",
    "version": "версии",
    "versions": "версий",
    "queue": "очереди",
    "line": "строки",
    "size": "размера",
    "cache": "кэша",
    "cleanup": "очистки",
    "support": "поддержки",
    "handling": "обработки",
    "safety": "безопасности",
    "release-notes": "описания релизов",
    "release-assets": "файлов релиза",
    "in": "в",
    "on": "в",
    "for": "для",
    "of": "—",
    "and": "и",
    "the": "",
    "a": "",
    "an": "",
    "to": "до",
    "with": "с",
    "without": "без",
    "across": "в",
}

ALLOWED_LATIN_TOKENS = {
    "lwjgl", "lwjgl3", "lwjgl3ify", "sdl", "sdl3", "gl", "opengl", "openal",
    "java", "jdk", "jvm", "jar", "jars", "gradle", "forge", "minecraft",
    "unimixins", "retrofuturabootstrap", "forgepatches", "rfb", "ci", "cd",
    "github", "actions", "release", "mapped", "null", "final", "classpath",
    "hotswap", "windows", "linux", "macos", "png", "gui", "ui", "ssl", "http",
    "https", "utf", "asm", "oc", "mcp", "bgra", "rgba", "bgr", "rgb",
}


def normalize_entry_list(value):
    """Normalize an override value (str or list[str]) into a list of non-empty strings."""
    if isinstance(value, str):
        text = value.strip()
        return [text] if text else []
    if isinstance(value, list):
        items = []
        for elem in value:
            if isinstance(elem, str) and elem.strip():
                items.append(elem.strip())
        return items
    return []


def load_custom_overrides():
    commit_map = {}
    subject_map = {}
    tag_map = {}
    if not OVERRIDE_FILE.is_file():
        return commit_map, subject_map, tag_map
    try:
        data = json.loads(OVERRIDE_FILE.read_text(encoding="utf-8"))
        if isinstance(data, dict):
            for k, v in (data.get("commits") or {}).items():
                items = normalize_entry_list(v)
                if isinstance(k, str) and items:
                    commit_map[k.strip().lower()] = items
            for k, v in (data.get("subjects") or {}).items():
                items = normalize_entry_list(v)
                if isinstance(k, str) and items:
                    subject_map[k.strip()] = items
            for tag, entries in (data.get("tags") or {}).items():
                if isinstance(tag, str) and isinstance(entries, list):
                    normalized = []
                    for entry in entries:
                        if isinstance(entry, str) and entry.strip():
                            normalized.append({"text": entry.strip(), "commit": ""})
                        elif isinstance(entry, dict) and isinstance(entry.get("text"), str) and entry["text"].strip():
                            normalized.append(
                                {
                                    "text": entry["text"].strip(),
                                    "commit": str(entry.get("commit", "")).strip(),
                                }
                            )
                    if normalized:
                        tag_map[tag.strip()] = normalized
    except Exception:
        pass
    return commit_map, subject_map, tag_map


def has_cyrillic(text):
    return bool(re.search(r"[А-Яа-яЁё]", text))


def has_untranslated_english(text):
    words = re.findall(r"[A-Za-z][A-Za-z0-9_-]*", text)
    for w in words:
        wl = w.lower()
        if wl in ALLOWED_LATIN_TOKENS:
            continue
        if re.fullmatch(r"v?\d+(?:\.\d+)*", wl):
            continue
        return True
    return False


def capitalize_ru(text):
    text = re.sub(r"\s{2,}", " ", text).strip(" :-")
    if not text:
        return text
    return text[0].upper() + text[1:]


def split_top_level_semicolons(text):
    """Split a Russian summary on top-level '; ' outside parentheses and backticks."""
    parts = []
    buf = []
    depth = 0
    in_backtick = False
    i = 0
    n = len(text)
    while i < n:
        ch = text[i]
        if ch == "`":
            in_backtick = not in_backtick
            buf.append(ch)
        elif not in_backtick:
            if ch == "(":
                depth += 1
                buf.append(ch)
            elif ch == ")":
                depth = max(0, depth - 1)
                buf.append(ch)
            elif ch == ";" and depth == 0 and (i + 1 == n or text[i + 1].isspace()):
                chunk = "".join(buf).strip(" :-")
                if chunk:
                    parts.append(capitalize_ru(chunk))
                buf = []
            else:
                buf.append(ch)
        else:
            buf.append(ch)
        i += 1
    tail = "".join(buf).strip(" :-")
    if tail:
        parts.append(capitalize_ru(tail))
    return parts if len(parts) > 1 else [text.strip()]


def extract_body_bullets(body):
    """Extract bullet lines ('- ...', '* ...', '• ...') from a git commit body."""
    if not body:
        return []
    bullets = []
    for raw_line in body.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if re.match(r"^(?:Co-authored-by|Signed-off-by|Reviewed-by|Change-Id):", line, flags=re.IGNORECASE):
            continue
        m = re.match(r"^(?:[-*•]|\d+\.)\s+(.+)$", line)
        if m:
            item = m.group(1).strip()
            if item:
                bullets.append(item)
    return bullets


def translate_single_text_to_russian(text, full_sha, custom_commits=None, custom_subjects=None):
    cleaned = text.strip()
    if not cleaned:
        return full_sha[:7]

    if custom_commits:
        sha_l = full_sha.lower()
        for prefix, ru_items in custom_commits.items():
            if sha_l.startswith(prefix) and len(ru_items) == 1:
                return ru_items[0]
    sha_l = full_sha.lower()
    for prefix, ru_val in COMMIT_DESCRIPTIONS_RU.items():
        if sha_l.startswith(prefix):
            items = normalize_entry_list(ru_val)
            if len(items) == 1:
                return items[0]

    if custom_subjects and cleaned in custom_subjects and len(custom_subjects[cleaned]) == 1:
        return custom_subjects[cleaned][0]
    if cleaned in EXACT_SUBJECT_RU:
        items = normalize_entry_list(EXACT_SUBJECT_RU[cleaned])
        if len(items) == 1:
            return items[0]

    if has_cyrillic(cleaned):
        return cleaned

    prefix_ru = ""
    conv_match = re.match(r"^([a-zA-Z]+)(?:\([^)]+\))?!?\s*:\s*(.+)$", cleaned)
    if conv_match:
        kind = conv_match.group(1).lower()
        if kind in CONVENTIONAL_PREFIX_RU:
            prefix_ru = CONVENTIONAL_PREFIX_RU[kind] + ": "

    # Handle "bump version to X" explicitly
    m_bump = re.match(r"^bump\s+version\s+(?:to\s+)?(.+)$", cleaned, flags=re.IGNORECASE)
    if m_bump:
        return f"Обновление версии до {m_bump.group(1).strip()}"

    # Handle "add <what> support [for <who>]" explicitly
    m_add_sup = re.match(r"^add\s+(.+?)\s+support(?:\s+for\s+(.+))?$", cleaned, flags=re.IGNORECASE)
    if m_add_sup and not prefix_ru:
        what = m_add_sup.group(1).strip()
        who = m_add_sup.group(2).strip() if m_add_sup.group(2) else ""
        what_ru = re.sub(
            r"[A-Za-z][A-Za-z0-9_-]*",
            lambda m: TERM_RU.get(m.group(0).lower(), m.group(0)),
            what,
        )
        if who:
            who_ru = who
            for en_phrase, ru_phrase in PHRASE_TRANSLATIONS_RU:
                pattern = r"(?<![A-Za-z0-9])" + re.escape(en_phrase) + r"(?![A-Za-z0-9])"
                who_ru = re.sub(pattern, ru_phrase, who_ru, flags=re.IGNORECASE)
            who_ru = re.sub(
                r"[A-Za-z][A-Za-z0-9_-]*",
                lambda m: TERM_RU.get(m.group(0).lower(), m.group(0)),
                who_ru,
            )
            return capitalize_ru(f"Добавлена поддержка {what_ru} для {who_ru}")
        return capitalize_ru(f"Добавлена поддержка {what_ru}")

    # Handle "improve/clean up <what> cleanup" explicitly
    m_imp_clean = re.match(r"^improve\s+(.+?)\s+cleanup(?:\s+and\s+(.+))?$", cleaned, flags=re.IGNORECASE)
    if m_imp_clean and not prefix_ru:
        target = m_imp_clean.group(1).strip()
        extra = m_imp_clean.group(2).strip() if m_imp_clean.group(2) else ""
        target_ru = re.sub(
            r"[A-Za-z][A-Za-z0-9_-]*",
            lambda m: TERM_RU.get(m.group(0).lower(), m.group(0)),
            target,
        )
        target_ru = re.sub(r"\bOpenAL\s+контекста\b", "контекста OpenAL", target_ru)
        if extra:
            extra_act = ""
            extra_body = extra
            m_ea = re.match(r"^([A-Za-z]+)\s+(.+)$", extra)
            if m_ea and m_ea.group(1).lower() in LEADING_ACTION_RU:
                extra_act = LEADING_ACTION_RU[m_ea.group(1).lower()].lower()
                extra_body = m_ea.group(2).strip()
            for en_phrase, ru_phrase in PHRASE_TRANSLATIONS_RU:
                pattern = r"(?<![A-Za-z0-9])" + re.escape(en_phrase) + r"(?![A-Za-z0-9])"
                extra_body = re.sub(pattern, ru_phrase, extra_body, flags=re.IGNORECASE)
            extra_ru = re.sub(
                r"[A-Za-z][A-Za-z0-9_-]*",
                lambda m: TERM_RU.get(m.group(0).lower(), m.group(0)),
                extra_body,
            )
            return capitalize_ru(f"Улучшение очистки {target_ru} и {extra_act} {extra_ru}")
        return capitalize_ru(f"Улучшение очистки {target_ru}")

    # Strip conventional commit prefix (e.g. "fix(input): ...", "feat: ...")
    prefix_ru = ""
    conv_match = re.match(r"^([a-zA-Z]+)(?:\([^)]+\))?!?\s*:\s*(.+)$", cleaned)
    body = cleaned
    if conv_match:
        kind = conv_match.group(1).lower()
        body = conv_match.group(2).strip()
        if kind in CONVENTIONAL_PREFIX_RU:
            prefix_ru = CONVENTIONAL_PREFIX_RU[kind] + ": "

    # Detect leading action verb
    action_ru = ""
    if not prefix_ru:
        m_act = re.match(r"^([A-Za-z]+)\s+(.+)$", body)
        if m_act and m_act.group(1).lower() in LEADING_ACTION_RU:
            action_ru = LEADING_ACTION_RU[m_act.group(1).lower()]
            body = m_act.group(2).strip()

    translated = body
    for en_phrase, ru_phrase in PHRASE_TRANSLATIONS_RU:
        pattern = r"(?<![A-Za-z0-9])" + re.escape(en_phrase) + r"(?![A-Za-z0-9])"
        translated = re.sub(pattern, ru_phrase, translated, flags=re.IGNORECASE)

    def replace_word(match):
        word = match.group(0)
        low = word.lower()
        if low in TERM_RU:
            return TERM_RU[low]
        if low in LEADING_ACTION_RU:
            return LEADING_ACTION_RU[low].lower()
        return word

    translated = re.sub(r"[A-Za-z][A-Za-z0-9_-]*", replace_word, translated)
    translated = re.sub(r"(?:^|\s)—(?:\s|$)", " ", translated)
    translated = re.sub(r"\s{2,}", " ", translated).strip(" :-")

    parts = []
    if prefix_ru:
        parts.append(prefix_ru)
    elif action_ru:
        parts.append(action_ru)
    if translated:
        parts.append(translated)
    result = " ".join(parts).strip()

    if not has_cyrillic(result) or has_untranslated_english(result):
        if action_ru:
            return f"{action_ru} в проекте"
        if prefix_ru:
            return f"{prefix_ru}изменения в проекте"
        return "Внесены изменения в проект"

    return capitalize_ru(result)


def translate_commit_to_change_items(subject, body, full_sha, custom_commits=None, custom_subjects=None):
    """Return a list of individual Russian change descriptions for a commit."""
    cleaned = subject.strip()

    # 1. Explicit per-commit override list in .github/release_notes_ru.json
    if custom_commits:
        sha_l = full_sha.lower()
        for prefix, ru_items in custom_commits.items():
            if sha_l.startswith(prefix):
                return ru_items

    # 2. Built-in commit override list
    sha_l = full_sha.lower()
    for prefix, ru_val in COMMIT_DESCRIPTIONS_RU.items():
        if sha_l.startswith(prefix):
            return normalize_entry_list(ru_val)

    # 3. Explicit subject override list
    if custom_subjects and cleaned in custom_subjects:
        return custom_subjects[cleaned]
    if cleaned in EXACT_SUBJECT_RU:
        return normalize_entry_list(EXACT_SUBJECT_RU[cleaned])

    # 4. Bullet points in commit message body ('- ...' lines) -> one row per bullet
    bullets = extract_body_bullets(body)
    if bullets:
        items = []
        for bullet in bullets:
            ru_item = translate_single_text_to_russian(bullet, full_sha)
            items.extend(split_top_level_semicolons(ru_item))
        if items:
            return items

    # 5. Fallback: translate subject and split top-level '; ' clauses into separate rows
    ru_subject = translate_single_text_to_russian(cleaned, full_sha, custom_commits, custom_subjects)
    return split_top_level_semicolons(ru_subject)


def git_out(args):
    return subprocess.check_output(["git"] + args, text=True, stderr=subprocess.DEVNULL).strip()


def rev_exists(ref):
    return (
        subprocess.run(
            ["git", "rev-parse", "-q", "--verify", ref],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        ).returncode
        == 0
    )


def collect_commits(release_tag, prev_tag, base_ref):
    raw_records = []
    rev_range = None
    if prev_tag and prev_tag != release_tag and rev_exists(prev_tag):
        rev_range = f"{prev_tag}..HEAD"
    elif base_ref and rev_exists(base_ref):
        rev_range = f"{base_ref}..HEAD"

    if rev_range:
        out = git_out(["log", "--no-merges", "--reverse", "--format=%H%x1f%h%x1f%s%x1f%b%x1e", rev_range])
        if out:
            for rec in out.split("\x1e"):
                rec = rec.strip()
                if not rec:
                    continue
                parts = rec.split("\x1f", 3)
                if len(parts) == 4:
                    raw_records.append(tuple(parts))

    if not raw_records:
        out = git_out(["log", "-1", "--format=%H%x1f%h%x1f%s%x1f%b", "HEAD"])
        if out:
            parts = out.split("\x1f", 3)
            if len(parts) == 4:
                raw_records.append(tuple(parts))

    custom_commits, custom_subjects, tag_map = load_custom_overrides()

    # If explicit per-tag breakdown exists in .github/release_notes_ru.json, prefer it
    if release_tag and release_tag in tag_map:
        default_sha, default_short = (raw_records[-1][0], raw_records[-1][1]) if raw_records else ("HEAD", "HEAD")
        change_rows = []
        for entry in tag_map[release_tag]:
            sha = entry["commit"] or default_sha
            short_sha = sha[:7] if sha != "HEAD" else default_short
            desc = entry["text"].replace("|", "\\|").strip()
            if desc:
                change_rows.append((sha, short_sha, desc))
        return change_rows

    seen = set()
    change_rows = []
    for full_sha, short_sha, subject, body in raw_records:
        if full_sha in seen:
            continue
        seen.add(full_sha)
        items = translate_commit_to_change_items(subject, body, full_sha, custom_commits, custom_subjects)
        for item_text in items:
            desc = item_text.replace("|", "\\|").strip() or short_sha
            change_rows.append((full_sha, short_sha, desc))
    return change_rows


def build_notes(release_tag, change_rows, repo, custom_install_lines=None):
    lines = [
        "## Внесённые изменения",
        "",
        "| # | Описание изменения | Коммит |",
        "| --- | --- | --- |",
    ]
    for idx, (full_sha, short_sha, description) in enumerate(change_rows, 1):
        if full_sha and full_sha != "HEAD" and re.fullmatch(r"[0-9a-fA-F]{7,40}", full_sha):
            url = f"https://github.com/{repo}/commit/{full_sha}"
            commit_cell = f"[`{short_sha}`]({url})"
        else:
            commit_cell = "—"
        lines.append(f"| {idx} | {description} | {commit_cell} |")

    lines += ["", "## Установка", ""]
    if custom_install_lines:
        lines += custom_install_lines
    else:
        lines += [
            "1. Установите Minecraft 1.7.10, совместимый Forge (рекомендуется Forge 10.13.4.1614) и Java 27.",
            f"2. Поместите `LWJGL3ify-{release_tag}.jar` в папку `mods` клиента и сервера. Для запуска на Java 27 требуется RetroFuturaBootstrap (`forgePatches`) и UniMixins — подробная инструкция находится в `README.MD`.",
            "3. Удалите предыдущие версии `lwjgl3ify`, если они имеются.",
            "4. При запуске на Java 27 (в том числе выделенного сервера) используйте флаги из `java9args.txt`: `--enable-native-access ALL-UNNAMED`, `--sun-misc-unsafe-memory-access=allow`, `--enable-final-field-mutation=ALL-UNNAMED` и необходимые `--add-opens`.",
        ]
    lines.append("")
    return "\n".join(lines)


def build_notes_for_tag(release_tag, repo):
    """Build release notes for a specific published tag using .github/release_notes_ru.json."""
    _, _, tag_map = load_custom_overrides()
    if release_tag not in tag_map:
        raise KeyError(f"Tag {release_tag} not found in {OVERRIDE_FILE}")
    change_rows = []
    for entry in tag_map[release_tag]:
        sha = entry["commit"]
        short_sha = sha[:7] if sha else ""
        desc = entry["text"].replace("|", "\\|").strip()
        if desc:
            change_rows.append((sha, short_sha, desc))
    return build_notes(release_tag, change_rows, repo)


def main():
    if len(sys.argv) >= 4 and sys.argv[1] == "--tag":
        release_tag = sys.argv[2]
        repo = sys.argv[3]
        sys.stdout.write(build_notes_for_tag(release_tag, repo))
        return

    if len(sys.argv) < 5:
        print(
            "Usage: generate_release_notes.py <release_tag> <prev_tag> <repo> <out_file> [base_ref]\n"
            "   or: generate_release_notes.py --tag <release_tag> <repo>",
            file=sys.stderr,
        )
        sys.exit(1)

    release_tag = sys.argv[1]
    prev_tag = sys.argv[2]
    repo = sys.argv[3]
    out_file = sys.argv[4]
    base_ref = sys.argv[5] if len(sys.argv) > 5 else "origin/v3.1.3"

    change_rows = collect_commits(release_tag, prev_tag, base_ref)
    text = build_notes(release_tag, change_rows, repo)
    with open(out_file, "w", encoding="utf-8") as f:
        f.write(text)


if __name__ == "__main__":
    main()
