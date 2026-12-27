#!/system/bin/sh
# ETA-K 定制分支与上游同步：保留定制、只吸收上游改动。
#
# 设计原则：
#   1. 定制全部以独立提交（前缀 fix(custom)/feat(custom)/chore）叠在 upstream/main 之上；
#   2. 同步时用 rebase，让定制提交始终浮在最新上游之上；
#   3. 冲突集中在少数「定制锚点文件」，rebase 时按 --theirs(上游) 取上游，
#      再重新套用定制改动，避免上游被定制反向覆盖。
#
# 用法：
#   sh scripts/sync-upstream.sh check     # 只看有没有新上游提交
#   sh scripts/sync-upstream.sh rebase    # 执行 rebase（冲突时给出指引）
#   sh scripts/sync-upstream.sh abort     # 放弃本次 rebase
#
# 注意：rebase 前务必确认工作区干净，且已 push 备份分支。

set -e

REMOTE="${UPSTREAM_REMOTE:-upstream}"
BRANCH="${UPSTREAM_BRANCH:-main}"

case "$1" in
  check)
    git fetch "$REMOTE" "$BRANCH"
    BASE=$(git merge-base HEAD "$REMOTE/$BRANCH")
    AHEAD=$(git rev-list --count "$BASE"..HEAD)
    BEHIND=$(git rev-list --count "$BASE".."$REMOTE/$BRANCH")
    echo "定制提交(本地独有): $AHEAD"
    echo "上游新提交(待吸收): $BEHIND"
    if [ "$BEHIND" -gt 0 ]; then
      echo "--- 上游新增 ---"
      git --no-pager log --oneline "$BASE".."$REMOTE/$BRANCH"
    fi
    ;;
  rebase)
    if [ -n "$(git status --porcelain)" ]; then
      echo "工作区不干净，先提交或 stash。"
      exit 1
    fi
    BACKUP="backup/pre-rebase-$(date +%Y%m%d-%H%M%S)"
    git branch "$BACKUP"
    echo "已备份当前分支到 $BACKUP"
    git fetch "$REMOTE" "$BRANCH"
    if ! git rebase "$REMOTE/$BRANCH"; then
      echo
      echo "=== rebase 冲突 ==="
      echo "冲突文件："
      git diff --name-only --diff-filter=U
      echo
      echo "处理约定："
      echo "  · 上游新增能力/修复 → 取上游：git checkout --theirs <file>"
      echo "  · 定制锚点（壁纸/技能/插件/包名/权限占位）→ 取本地后手工重套定制：git checkout --ours <file>"
      echo "  · 解决后：git add <file> && git rebase --continue"
      echo "  · 放弃：git rebase --abort"
      exit 1
    fi
    echo "rebase 完成，定制提交已浮到最新上游之上。"
    ;;
  abort)
    git rebase --abort
    echo "已放弃本次 rebase。"
    ;;
  *)
    echo "用法: sh scripts/sync-upstream.sh {check|rebase|abort}"
    exit 1
    ;;
esac
