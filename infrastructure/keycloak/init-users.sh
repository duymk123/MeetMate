#!/bin/bash
# Thêm tài khoản của 4 thành viên nhóm (team-users.json) vào realm meetmate rồi thoát. --import-realm chỉ chạy lần
# đầu, còn script này chạy mỗi lần bật nên máy đã có dữ liệu Keycloak cũng có tài khoản. Chạy lại an toàn: tài khoản
# đã có thì bỏ qua, không đổi mật khẩu.
set -eu

kcadm=/opt/keycloak/bin/kcadm.sh
config=/tmp/kcadm.config
"$kcadm" config credentials --config "$config" --server http://keycloak:8080 --realm master \
  --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD"
"$kcadm" create partialImport --config "$config" -r meetmate -f /scripts/team-users.json >/dev/null
echo "Keycloak team users ready"
