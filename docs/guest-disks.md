# 게스트 디스크 추가·삭제

`ListGuestDisksUseCase`, `AddGuestDiskUseCase`, `DeleteGuestDiskUseCase`는 팀이 소유한 LXC·QEMU 게스트의 디스크를 다룹니다. HTTP 경로는 아직 없습니다. 게스트 기록(`GuestPersistenceForGuestPort`)의 구현이 컨테이너 생성(#67)에서 들어오면 연결합니다.

## 동작

- 팀원(또는 관리자)만 쓸 수 있습니다. 노드는 저장하지 않고 VMID로 `GET /cluster/resources`에서 찾습니다. 기록과 종류가 다르면 게스트가 없는 것으로 봅니다.
- 목록에는 그 게스트가 소유한 볼륨만 나옵니다. 호스트 경로 마운트와 다른 VMID의 볼륨은 숨기지만, 그 슬롯을 비어 있다고 보지는 않습니다.
- 추가: 루트 디스크와 같은 스토리지에 만듭니다. 크기는 1GiB부터 `guest.disk.max-gib`(기본 100, `GUEST_DISK_MAX_GIB`)까지이고, 요청 크기 전부가 여유로 남아 있어야 합니다. 게스트 하나의 추가 디스크 합계는 `guest.disk.max-total-gib`(기본 200, `GUEST_DISK_MAX_TOTAL_GIB`)를 넘을 수 없습니다. 떼어 내기만 한 디스크도 합계에 들어갑니다. 팀별 총 할당량은 검사하지 않습니다.
- LXC는 마운트 경로가 필수이고 `backup=1`로 만듭니다. Proxmox는 이 옵션이 없는 추가 볼륨을 백업에서 뺍니다. QEMU는 `scsi1`~`scsi30`에 붙이며 게스트 안에서 직접 포맷하고 마운트해야 합니다.
- 삭제할 디스크는 슬롯이 아니라 목록의 `id`로 가리킵니다. Proxmox는 지운 디스크의 슬롯과 볼륨 이름을 다시 쓰므로 `id`에 볼륨 생성 시각을 넣었습니다. 목록을 본 뒤 같은 자리에 새 디스크가 생겼으면 `DiskNotFound`로 거절합니다. ZFS와 RBD는 생성 시각을 주지 않아 볼륨 이름만으로 구분하고, 디렉터리 스토리지는 디스크에 쓸 때마다 값이 바뀌므로 정지한 뒤 목록을 다시 조회해야 합니다.
- 삭제: 볼륨까지 지우며 되돌릴 수 없습니다. 게스트가 정지해 있고 스냅샷이 없어야 합니다. 루트·부팅 디스크는 지울 수 없습니다.
- 삭제는 두 단계입니다. 디스크를 떼면 볼륨이 `unusedN`으로 남고, 같은 볼륨이고 게스트가 여전히 정지해 있는지 확인한 뒤 그 항목을 지웁니다. 중간에 끊기면 목록에 `unusedN`으로 보이며 같은 `id`로 다시 지울 수 있습니다.
- 재시작해야 반영되는 변경은 `pending`으로 표시합니다.

## 실패 구분

| 예외 | 뜻 |
|---|---|
| `ProxmoxUnavailable` | 조회에 실패했고 아무것도 바꾸지 않았습니다 |
| `ProxmoxRejected` | Proxmox가 거절했고 설정 digest가 그대로입니다 |
| `OutcomeUnknown` | 적용 여부를 모릅니다. 자동으로 재시도하지 않으니 목록을 다시 조회해야 합니다 |

모든 변경은 읽을 때 받은 `digest`를 함께 보내서, 그 사이 설정이 바뀌었으면 Proxmox가 거절합니다.

## 필요한 토큰 권한

`VM.Audit`, `VM.Config.Disk`(`/vms/{vmid}`), `Datastore.AllocateSpace`, `Datastore.Audit`(`/storage/{storage}`).

## 근거

Proxmox 공식 소스를 읽고 정했습니다. 설치된 PVE에서 실행해 확인한 결과는 아닙니다.

- [LXC 설정 변경 API](https://github.com/proxmox/pve-container/blob/045dd6d6a753f58cd5467d2be84f5d72325fdb78/src/PVE/API2/LXC/Config.pm)와 [pending·unused 처리](https://github.com/proxmox/pve-container/blob/045dd6d6a753f58cd5467d2be84f5d72325fdb78/src/PVE/LXC/Config.pm)
- [QEMU 설정 변경 API](https://github.com/proxmox/qemu-server/blob/f3896e47bef4c01587ecd38656f1ef22d4d40e3e/src/PVE/API2/Qemu.pm). `unlink`는 `digest`를 받지 않아 `PUT config`의 `delete`를 씁니다. `force`는 삭제를 예약으로 먼저 저장해서, 볼륨 제거가 실패하면 다음 변경이나 시작 때 지워지므로 쓰지 않습니다.
- [볼륨 이름 할당과 생성 시각](https://github.com/proxmox/pve-storage/blob/3ac027fd9fcd8fdfe6bb3acb1e4b58e8cd1cfde8/src/PVE/Storage/Plugin.pm)
