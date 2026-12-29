# Problema conhecido: rega com exatamente 5 mm de chuva

**O que acontece:** num dia com 5 mm de chuva, o programa ainda manda regar.

```text
python horta.py hoje --data 2026-03-10 --chuva 5
```

**O que deveria acontecer:** pelo RF-03, 5 mm já bastam, e a lista fica vazia. Com 5,1 mm ela fica.

Nenhum teste cobre esse valor, e por isso a suíte passa. O defeito está aqui de propósito, para você ver
o DocGen planejar, propor e conferir uma correção pequena.
