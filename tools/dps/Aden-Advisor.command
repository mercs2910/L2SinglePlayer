#!/bin/zsh
set -eu
export PATH="/opt/homebrew/bin:/usr/local/bin:$HOME/.local/bin:$PATH"
cd "${0:A:h}"
if [[ ! -f advise.mjs ]]; then
  cd repo/tools/dps
fi
print 'Echoes of Aden · Порадник бафів'
print '1   Локальний підбір без інтернету'
print '2   Codex через ChatGPT'
print '3   Claude Code'
print 'У режимах 2 і 3 опис ситуації отримує вибраний клієнт. Діють ліміти підписки.'
read -r 'choice?Вибери режим [1]  '
case "$choice" in
  1|"") flags=() ;;
  2) flags=(--codex) ;;
  3) flags=(--claude) ;;
  *) print 'Невідомий режим'; exit 1 ;;
esac
print 'Наприклад «Лучник 78, БД, СвС, один хіл і один бафер»'
print 'Або «Пачка, паладин 78, маг 78, лучник 78, варк 80, бішоп 80, БД 78»'
read -r 'query?Твій запит  '
[[ -n "$query" ]] || exit 0
print -r -- "$query" | node advise.mjs "${flags[@]}" --open --brief -
