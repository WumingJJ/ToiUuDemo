#!/bin/sh
# Chay tren VPS (Ubuntu) bang user ubuntu, sau khi da: cai postgresql, tao /etc/toiuu-demo.env
# (chu so huu ubuntu, quyen 600), cai uv, clone repo vao ~/ToiUuDemo.
#   sh ~/ToiUuDemo/deploy/deploy.sh          # cap nhat code + khoi dong lai
#   sh ~/ToiUuDemo/deploy/deploy.sh --seed   # them: tao lai du lieu + anh (~1-2 phut)
set -e
cd ~/ToiUuDemo && git pull --ff-only
cd backend && ~/.local/bin/uv sync --frozen
if [ "$1" = "--seed" ]; then
  sudo systemctl stop toiuu-demo 2>/dev/null || true
  set -a; . /etc/toiuu-demo.env; set +a
  ~/.local/bin/uv run --frozen python -m app.seed
fi
sudo cp ~/ToiUuDemo/deploy/toiuu-demo.service /etc/systemd/system/toiuu-demo.service
sudo systemctl daemon-reload
sudo systemctl enable --now toiuu-demo
sudo systemctl restart toiuu-demo
