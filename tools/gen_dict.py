#!/usr/bin/env python3
"""Build app/src/main/assets/kibo_dict.bin.

Sources (all MIT licensed):
  * https://github.com/mozillazg/pinyin-data          (character readings)
  * https://github.com/mozillazg/phrase-pinyin-data   (phrase readings)
  * https://github.com/fxsjy/jieba                    (word frequencies)

The repository commits the generated binary so a normal Gradle build never
needs the network. Run this script only when refreshing the dictionary:

  nix run nixpkgs#python3 -- tools/gen_dict.py
"""

from __future__ import annotations

import argparse
import os
import re
import struct
import sys
import unicodedata
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, "tools", ".cache")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "kibo_dict.bin")
NOTICE = os.path.join(ROOT, "app", "src", "main", "assets", "DICT_NOTICE.txt")

SOURCES = {
    "chars.txt": "https://raw.githubusercontent.com/mozillazg/pinyin-data/master/pinyin.txt",
    "phrase.txt": "https://raw.githubusercontent.com/mozillazg/phrase-pinyin-data/master/pinyin.txt",
    "jieba.txt": "https://raw.githubusercontent.com/fxsjy/jieba/master/jieba/dict.txt",
}

HAN = re.compile(r"^[\u3400-\u4dbf\u4e00-\u9fff]+$")
SYLLABLE = re.compile(r"^[a-z]+$")
CHAR_LINE = re.compile(r"^U\+([0-9A-Fa-f]+):\s*([^#]+)")

MAX_WORD_LEN = 4
MAX_WORDS = 55_000
MAX_READINGS_PER_CHAR = 3

# Very common phrases that neither source list contains. Keep this small and
# prefer two-syllable phrases; longer sentences are composed by the IME at
# runtime, and large artificial frequencies would distort candidate ranking.
SUPPLEMENTAL = {
    "我的": (["wo", "de"], 60_000),
    "你的": (["ni", "de"], 45_000),
    "他的": (["ta", "de"], 40_000),
    "她的": (["ta", "de"], 30_000),
    "好的": (["hao", "de"], 45_000),
    "是的": (["shi", "de"], 40_000),
    "我是": (["wo", "shi"], 40_000),
    "你是": (["ni", "shi"], 35_000),
    "他是": (["ta", "shi"], 25_000),
    "晚安": (["wan", "an"], 4_000),
    "再见": (["zai", "jian"], 8_000),
    "你好吗": (["ni", "hao", "ma"], 1_000),
    "多少钱": (["duo", "shao", "qian"], 2_000),
    "你几岁": (["ni", "ji", "sui"], 500),
}

# Conversational phrases. These are mostly pronoun + verb or greeting patterns
# that lexical dictionaries do not record as words. Frequencies are deliberately
# modest: they should beat obscure dictionary words, not the core vocabulary.
SUPPLEMENTAL.update({
    # Everyday pronoun + verb combinations.
    "我对": (["wo", "dui"], 6_000),
    "我等": (["wo", "deng"], 5_000),
    "我想": (["wo", "xiang"], 12_000),
    "我说": (["wo", "shuo"], 10_000),
    "我看": (["wo", "kan"], 8_000),
    "我做": (["wo", "zuo"], 5_000),
    "我去": (["wo", "qu"], 8_000),
    "我要": (["wo", "yao"], 10_000),
    "我给": (["wo", "gei"], 4_000),
    "我问": (["wo", "wen"], 4_000),
    "我懂": (["wo", "dong"], 5_000),
    "我爱": (["wo", "ai"], 4_000),
    "我爱你们": (["wo", "ai", "ni", "men"], 2_000),
    "我爱你": (["wo", "ai", "ni"], 8_000),
    "我想你": (["wo", "xiang", "ni"], 5_000),
    "我等你": (["wo", "deng", "ni"], 3_000),
    "我帮你": (["wo", "bang", "ni"], 4_000),
    "你帮我": (["ni", "bang", "wo"], 4_000),
    "帮我": (["bang", "wo"], 5_000),
    "帮你": (["bang", "ni"], 4_000),
    "等我": (["deng", "wo"], 5_000),
    "等你": (["deng", "ni"], 4_000),
    "告诉我": (["gao", "su", "wo"], 5_000),
    "你知道": (["ni", "zhi", "dao"], 6_000),
    "你觉得": (["ni", "jue", "de"], 5_000),
    "我觉得": (["wo", "jue", "de"], 8_000),
    "我知道": (["wo", "zhi", "dao"], 8_000),
    "我不知道": (["wo", "bu", "zhi", "dao"], 8_000),
    "我明白": (["wo", "ming", "bai"], 4_000),
    "我明白了": (["wo", "ming", "bai", "le"], 2_500),
    "我知道了": (["wo", "zhi", "dao", "le"], 3_000),
    "我同意": (["wo", "tong", "yi"], 2_500),
    "我错了": (["wo", "cuo", "le"], 3_000),
    "我不懂": (["wo", "bu", "dong"], 3_000),
    # Greetings, thanks and conversational glue.
    "你好": (["ni", "hao"], 15_000),
    "你们": (["ni", "men"], 20_000),
    "他们": (["ta", "men"], 18_000),
    "她们": (["ta", "men"], 12_000),
    "咱们": (["zan", "men"], 8_000),
    "谢谢": (["xie", "xie"], 8_000),
    "谢谢你": (["xie", "xie", "ni"], 6_000),
    "多谢": (["duo", "xie"], 2_500),
    "不客气": (["bu", "ke", "qi"], 4_000),
    "对不起": (["dui", "bu", "qi"], 6_000),
    "没关系": (["mei", "guan", "xi"], 5_000),
    "不好意思": (["bu", "hao", "yi", "si"], 5_000),
    "麻烦你": (["ma", "fan", "ni"], 3_000),
    "麻烦你了": (["ma", "fan", "ni", "le"], 2_500),
    "没事": (["mei", "shi"], 6_000),
    "没事吧": (["mei", "shi", "ba"], 2_500),
    "没问题": (["mei", "wen", "ti"], 4_000),
    "别担心": (["bie", "dan", "xin"], 2_500),
    "放心": (["fang", "xin"], 4_000),
    "请问": (["qing", "wen"], 5_000),
    "请进": (["qing", "jin"], 2_000),
    "慢走": (["man", "zou"], 2_000),
    "保重": (["bao", "zhong"], 2_000),
    "拜拜": (["bai", "bai"], 3_000),
    "恭喜": (["gong", "xi"], 3_000),
    "恭喜发财": (["gong", "xi", "fa", "cai"], 2_000),
    "生日快乐": (["sheng", "ri", "kuai", "le"], 4_000),
    "新年快乐": (["xin", "nian", "kuai", "le"], 4_000),
    "一路顺风": (["yi", "lu", "shun", "feng"], 1_500),
    "加油": (["jia", "you"], 5_000),
    "厉害": (["li", "hai"], 4_000),
    "早安": (["zao", "an"], 3_000),
    "早上好": (["zao", "shang", "hao"], 4_000),
    "中午好": (["zhong", "wu", "hao"], 2_000),
    "下午好": (["xia", "wu", "hao"], 2_000),
    "晚上好": (["wan", "shang", "hao"], 3_000),
    "明天见": (["ming", "tian", "jian"], 3_000),
    "好久不见": (["hao", "jiu", "bu", "jian"], 3_000),
    # Short questions and answers.
    "是吗": (["shi", "ma"], 6_000),
    "不是": (["bu", "shi"], 12_000),
    "不是吧": (["bu", "shi", "ba"], 3_000),
    "真的吗": (["zhen", "de", "ma"], 5_000),
    "真的": (["zhen", "de"], 5_000),
    "假的": (["jia", "de"], 1_500),
    "好吗": (["hao", "ma"], 3_000),
    "行吗": (["xing", "ma"], 3_000),
    "可以吗": (["ke", "yi", "ma"], 4_000),
    "不可以": (["bu", "ke", "yi"], 4_000),
    "不行": (["bu", "xing"], 6_000),
    "还好": (["hai", "hao"], 4_000),
    "好吧": (["hao", "ba"], 4_000),
    "对吧": (["dui", "ba"], 3_000),
    "是吧": (["shi", "ba"], 3_000),
    "没错": (["mei", "cuo"], 3_000),
    "当然": (["dang", "ran"], 5_000),
    "可能": (["ke", "neng"], 6_000),
    "应该": (["ying", "gai"], 5_000),
    "随便": (["sui", "bian"], 3_000),
    "在吗": (["zai", "ma"], 6_000),
    "有空": (["you", "kong"], 5_000),
    "你是谁": (["ni", "shi", "shui"], 3_000),
    "在哪里": (["zai", "na", "li"], 3_000),
    "你叫什么": (["ni", "jiao", "shen", "me"], 3_000),
    "你多大了": (["ni", "duo", "da", "le"], 2_000),
    "你吃了吗": (["ni", "chi", "le", "ma"], 2_000),
    "我吃过了": (["wo", "chi", "guo", "le"], 1_500),
    "你在干嘛": (["ni", "zai", "gan", "ma"], 3_000),
    "我在忙": (["wo", "zai", "mang"], 2_000),
    "什么时候": (["shen", "me", "shi", "hou"], 4_000),
    "干什么": (["gan", "shen", "me"], 4_000),
    # Short reactions and plans.
    "好的吧": (["hao", "de", "ba"], 1_500),
    "太好了": (["tai", "hao", "le"], 5_000),
    "太棒了": (["tai", "bang", "le"], 4_000),
    "真棒": (["zhen", "bang"], 3_000),
    "不错": (["bu", "cuo"], 5_000),
    "很好": (["hen", "hao"], 5_000),
    "非常好": (["fei", "chang", "hao"], 2_500),
    "好笑": (["hao", "xiao"], 2_000),
    "好吃": (["hao", "chi"], 4_000),
    "好喝": (["hao", "he"], 1_500),
    "好看": (["hao", "kan"], 4_000),
    "好听": (["hao", "ting"], 3_000),
    "好玩": (["hao", "wan"], 3_000),
    "好累": (["hao", "lei"], 2_000),
    "好饿": (["hao", "e"], 1_500),
    "好困": (["hao", "kun"], 1_500),
    "好烦": (["hao", "fan"], 1_500),
    "我饿了": (["wo", "e", "le"], 3_000),
    "我累了": (["wo", "lei", "le"], 2_500),
    "我到了": (["wo", "dao", "le"], 3_000),
    "快到了": (["kuai", "dao", "le"], 2_500),
    "我回来了": (["wo", "hui", "lai", "le"], 2_500),
    "你回来了": (["ni", "hui", "lai", "le"], 2_000),
    "我在家": (["wo", "zai", "jia"], 2_000),
    "等我一下": (["deng", "wo", "yi", "xia"], 3_000),
    "等一下": (["deng", "yi", "xia"], 6_000),
    "我马上到": (["wo", "ma", "shang", "dao"], 2_000),
    "马上": (["ma", "shang"], 4_000),
    "我想吃": (["wo", "xiang", "chi"], 3_000),
    "我想睡觉": (["wo", "xiang", "shui", "jiao"], 2_000),
    "我想回家": (["wo", "xiang", "hui", "jia"], 2_000),
    "我要这个": (["wo", "yao", "zhe", "ge"], 3_000),
    "我要那个": (["wo", "yao", "na", "ge"], 2_000),
    "太贵了": (["tai", "gui", "le"], 3_000),
    "便宜点": (["pian", "yi", "dian"], 2_000),
    "快点": (["kuai", "dian"], 4_000),
    "慢点": (["man", "dian"], 2_500),
    "小心": (["xiao", "xin"], 4_000),
    "小心点": (["xiao", "xin", "dian"], 2_000),
    "注意安全": (["zhu", "yi", "an", "quan"], 2_000),
    "需要帮忙": (["xu", "yao", "bang", "mang"], 2_000),
    "帮帮我": (["bang", "bang", "wo"], 2_500),
    "别走": (["bie", "zou"], 2_500),
    "别哭": (["bie", "ku"], 1_500),
    "开玩笑": (["kai", "wan", "xiao"], 2_500),
    "别开玩笑": (["bie", "kai", "wan", "xiao"], 1_500),
    "认真点": (["ren", "zhen", "dian"], 1_500),
    # Common verb complements.
    "回来": (["hui", "lai"], 3_000),
    "过来": (["guo", "lai"], 3_000),
    "出来": (["chu", "lai"], 3_000),
    "进去": (["jin", "qu"], 2_000),
    "出去": (["chu", "qu"], 2_500),
    "起来": (["qi", "lai"], 3_000),
    "坐下": (["zuo", "xia"], 2_000),
    "看看": (["kan", "kan"], 4_000),
    "试试": (["shi", "shi"], 3_000),
    "试试看": (["shi", "shi", "kan"], 2_000),
    "走吧": (["zou", "ba"], 3_000),
    "来吧": (["lai", "ba"], 2_500),
    "睡吧": (["shui", "ba"], 2_000),
    "吃饭": (["chi", "fan"], 5_000),
    "睡觉": (["shui", "jiao"], 4_000),
    "上班": (["shang", "ban"], 4_000),
    "下班": (["xia", "ban"], 3_000),
    "回家": (["hui", "jia"], 4_000),
    "出门": (["chu", "men"], 3_000),
    "我喜欢": (["wo", "xi", "huan"], 4_000),
    "我喜欢你": (["wo", "xi", "huan", "ni"], 4_000),
    "记得": (["ji", "de"], 4_000),
    "忘了": (["wang", "le"], 3_000),
    "开始了": (["kai", "shi", "le"], 2_000),
    "结束了": (["jie", "shu", "le"], 1_500),
    "好吃吗": (["hao", "chi", "ma"], 2_000),
    "开心": (["kai", "xin"], 3_000),
    "难过": (["nan", "guo"], 2_000),
    "生气": (["sheng", "qi"], 2_500),
    "害怕": (["hai", "pa"], 2_000),
})


def download(prefix: str) -> None:
    os.makedirs(CACHE, exist_ok=True)
    for name, url in SOURCES.items():
        path = os.path.join(CACHE, name)
        if os.path.exists(path) and os.path.getsize(path) > 0:
            continue
        fetch = url if not prefix else prefix + url
        print(f"download {name} <- {fetch}")
        with urllib.request.urlopen(fetch, timeout=90) as response:
            data = response.read()
        with open(path, "wb") as handle:
            handle.write(data)


def normalize_syllable(text: str) -> str:
    text = text.strip().lower().replace("ü", "v").replace("Ü", "v")
    text = unicodedata.normalize("NFD", text)
    text = "".join(ch for ch in text if not unicodedata.combining(ch))
    text = text.replace("'", "").replace("’", "")
    return text


def parse_chars(path: str):
    readings: dict[str, list[str]] = {}
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            match = CHAR_LINE.match(line)
            if not match:
                continue
            char = chr(int(match.group(1), 16))
            if not HAN.match(char):
                continue
            values = []
            for item in match.group(2).split(","):
                value = normalize_syllable(item)
                if SYLLABLE.match(value) and value not in values:
                    values.append(value)
            if values:
                readings[char] = values[:MAX_READINGS_PER_CHAR]
    return readings


def parse_phrases(path: str):
    phrases: dict[str, list[str]] = {}
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            if line.startswith("#"):
                continue
            word, sep, pinyin = line.partition(":")
            if not sep:
                continue
            word = word.strip()
            if not word or len(word) > MAX_WORD_LEN or not HAN.match(word):
                continue
            syllables = [normalize_syllable(item) for item in pinyin.split()]
            syllables = [item for item in syllables if item]
            if len(syllables) != len(word) or not all(SYLLABLE.match(item) for item in syllables):
                continue
            phrases[word] = syllables
    return phrases


def parse_jieba(path: str):
    words: dict[str, int] = {}
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            parts = line.split()
            if len(parts) < 2:
                continue
            word = parts[0]
            if len(word) > MAX_WORD_LEN or not HAN.match(word):
                continue
            try:
                frequency = int(parts[1])
            except ValueError:
                continue
            if frequency > words.get(word, 0):
                words[word] = frequency
    return words


def gb2312_chars() -> set[str]:
    result = set()
    for code in range(0xA1A1, 0xF7FF):
        try:
            char = bytes((code >> 8, code & 0xFF)).decode("gb2312")
        except UnicodeDecodeError:
            continue
        if HAN.match(char):
            result.add(char)
    return result


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--proxy-prefix",
        default="https://ghproxy.net/",
        help="prefix for raw.githubusercontent.com (empty for direct access)",
    )
    args = parser.parse_args()

    download(args.proxy_prefix)
    chars = parse_chars(os.path.join(CACHE, "chars.txt"))
    phrases = parse_phrases(os.path.join(CACHE, "phrase.txt"))
    jieba = parse_jieba(os.path.join(CACHE, "jieba.txt"))
    common = gb2312_chars()

    print(f"chars={len(chars)} phrases={len(phrases)} jieba={len(jieba)}")

    entries: dict[tuple[str, tuple[str, ...]], int] = {}

    def add(word: str, syllables: list[str], frequency: int) -> None:
        if not syllables or len(syllables) != len(word):
            return
        if not all(SYLLABLE.match(item) for item in syllables):
            return
        key = (word, tuple(syllables))
        if frequency > entries.get(key, -1):
            entries[key] = frequency

    # Single characters: jieba-ranked first, then the rest of GB2312 so less
    # common characters remain typeable.
    single_candidates = {word for word in jieba if len(word) == 1} | common
    for char in single_candidates:
        frequency = jieba.get(char, 0)
        for index, syllable in enumerate(chars.get(char, [])):
            # Rare readings of polyphonic characters should not inherit the
            # full frequency of the character (省 xǐng vs shěng, 行 xíng vs háng).
            reading_frequency = frequency if index == 0 else frequency // 12
            add(char, [syllable], reading_frequency)

    # Multi-character words. Exact phrase pinyin wins; otherwise compose the
    # primary reading of each character so common words not covered by the
    # phrase list still work.
    ranked_words = sorted(
        (word for word in jieba if len(word) > 1),
        key=lambda word: -jieba[word],
    )
    chosen = ranked_words[:MAX_WORDS]
    for word in chosen:
        if word in phrases:
            add(word, phrases[word], jieba[word])
            continue
        syllables = []
        for char in word:
            options = chars.get(char)
            if not options:
                break
            syllables.append(options[0])
        if len(syllables) == len(word):
            add(word, syllables, jieba[word])

    for word, syllables in phrases.items():
        if len(word) > 1:
            add(word, syllables, jieba.get(word, 0))

    for word, (syllables, frequency) in SUPPLEMENTAL.items():
        add(word, syllables, max(frequency, jieba.get(word, 0)))

    # Build the syllable table and sorted entries.
    syllables = sorted({item for _, sequence in entries for item in sequence})
    ids = {syllable: index for index, syllable in enumerate(syllables)}
    rows = []
    for (word, sequence), frequency in entries.items():
        rows.append((word, tuple(ids[item] for item in sequence), frequency))
    rows.sort(key=lambda row: (row[1], -row[2], row[0]))

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "wb") as out:
        out.write(b"KBD1")
        out.write(struct.pack(">I", len(syllables)))
        for syllable in syllables:
            data = syllable.encode("ascii")
            out.write(struct.pack(">B", len(data)))
            out.write(data)
        out.write(struct.pack(">I", len(rows)))
        for word, sequence, frequency in rows:
            data = word.encode("utf-8")
            out.write(struct.pack(">B", len(data)))
            out.write(data)
            out.write(struct.pack(">B", len(sequence)))
            out.write(struct.pack(">i", frequency))
            for syllable_id in sequence:
                out.write(struct.pack(">H", syllable_id))

    with open(NOTICE, "w", encoding="utf-8") as notice:
        notice.write(
            "Kibo offline dictionary\n"
            "=======================\n\n"
            "Generated by tools/gen_dict.py. Sources:\n"
            "- pinyin-data (MIT), https://github.com/mozillazg/pinyin-data\n"
            "- phrase-pinyin-data (MIT), https://github.com/mozillazg/phrase-pinyin-data\n"
            "- jieba (MIT), https://github.com/fxsjy/jieba\n\n"
            "A small curated supplemental phrase list is added for common phrases\n"
            "that are missing from those sources.\n\n"
            "The binary contains toneless pinyin, no source text is shipped.\n"
        )

    print(f"wrote {OUT}: {len(rows)} entries, {len(syllables)} syllables, {os.path.getsize(OUT)} bytes")
    for word in ("你好", "中国", "我们", "现在", "银行", "重庆", "行"):
        sample = [(sequence, frequency) for (w, sequence), frequency in entries.items() if w == word]
        print(f"  {word}: {sample[:3]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
