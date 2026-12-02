# ベンチマーク結果

## GSM8K（小学校算数の文章題・英語）

| システム | 正答率 | 備考 |
|---|---|---|
| 極AI（学習なし・規則ベース `WordMath`） | **2.88%**（38/1319） | test を1回だけ実行。規則調整は train（3.49%）のみで実施 |
| 参考: 「最後の数字を答える」だけ | 2.27% | 無作為に近い基準線 |
| 参考: 「全部の数字を足す」だけ | 0.83% | 同上 |
| Claude 3.5 Sonnet（Anthropic 公表値, 2024） | 96.4% | 本環境では未実行（APIキーなし） |

再現: `GSM8K_FILE=path/to/test.jsonl ./gradlew :app:testDebugUnitTest --tests '*Gsm8kBench*' -i`

## 実行できなかったもの
- MMLU: 配布元への接続が拒否されたため未実行
- Sonnet 5.5 の実測: API キーがないため未実行
