#!/bin/bash
# Chuẩn bị realm meetmate rồi thoát: thêm tài khoản của 4 thành viên nhóm (team-users.json) và scope kc-admin-api cho
# auth-service. --import-realm chỉ chạy lần đầu, còn script này chạy mỗi lần bật nên máy đã có dữ liệu Keycloak cũng
# được bổ sung. Chạy lại an toàn: tài khoản đã có thì bỏ qua, không đổi mật khẩu.
set -eu

kcadm=/opt/keycloak/bin/kcadm.sh
config=/tmp/kcadm.config
"$kcadm" config credentials --config "$config" --server http://keycloak:8080 --realm master \
  --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD"
"$kcadm" create partialImport --config "$config" -r meetmate -f /scripts/team-users.json >/dev/null
echo "Keycloak team users ready"

# Từ Keycloak 26.8, Admin API trả 401 cho token không có scope kc-admin-api. auth-service gọi Admin API khi đăng ký,
# đặt lại mật khẩu, khóa tài khoản. Realm tạo trước khi meetmate-realm.json có scope này được bổ sung ở đây.
client=$("$kcadm" get clients --config "$config" -r meetmate -q clientId=meetmate-auth-service --fields id --format csv --noquotes)
scope=$("$kcadm" get client-scopes --config "$config" -r meetmate --fields id,name --format csv --noquotes | sed -n 's/,kc-admin-api$//p')
if [ -z "$client" ] || [ -z "$scope" ]; then
  echo "Missing client meetmate-auth-service or scope kc-admin-api" >&2
  exit 1
fi
"$kcadm" update "clients/$client/default-client-scopes/$scope" --config "$config" -r meetmate -b '{}'
echo "Keycloak admin scope ready"
