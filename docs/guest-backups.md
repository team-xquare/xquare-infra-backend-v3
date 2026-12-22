# 게스트 백업 생성·복원

`ListGuestBackupsUseCase`, `CreateGuestBackupUseCase`, `RestoreGuestBackupUseCase`, `GetGuestTaskUseCase`는 팀이 소유한 LXC·QEMU 게스트를 vzdump로 백업하고 복원합니다. HTTP 경로는 [디스크](guest-disks.md)와 같은 이유로 아직 없습니다.

## 동작

- 백업과 복원은 작업을 시작만 하고 작업 ID를 돌려줍니다. 진행 상태는 `GetGuestTaskUseCase`로 조회합니다. 복원 작업은 새 게스트의 VMID로 조회합니다.
- 백업은 `guest.backup.storage`(`GUEST_BACKUP_STORAGE`)에 저장합니다. 비어 있으면 백업과 복원을 모두 거절합니다. 같은 게스트의 백업이 진행 중이면 새로 시작하지 않습니다. 작업 목록과 게스트의 `lock=backup`을 함께 봅니다. 동시에 온 요청은 서버 한 대 안에서만 막으므로, 서버를 여러 대로 늘리면 공유 잠금이 필요합니다.
- **배포 전에 Proxmox 백업 스토리지에 `prune-backups`를 설정해야 합니다.** 백업 횟수를 여기서 제한하지 않으므로 설정이 없으면 계속 쌓입니다.
- LXC의 추가 디스크는 `includedInBackup`이 참일 때만 내용이 백업됩니다. 아니면 복원한 게스트에 빈 디스크로 만들어집니다.
- 복원은 팀마다 한 번에 하나만 합니다.
- 팀의 게스트는 `guest.max-per-team`(기본 3, `GUEST_MAX_PER_TEAM`)개까지입니다. LXC와 QEMU, 복원 중인 게스트를 모두 셉니다. 복원할 때만 하나 더(기본 4개까지) 허용하고, 그것도 찼으면 `GuestQuotaExceeded`로 거절합니다. 원본을 지우면 그 백업으로 복원할 수 없어서, 다 찬 팀도 원본을 둔 채 복원할 수 있게 했습니다. 복원한 뒤 원본을 지우지 않으면 4개로 남고, 그동안 새로 만들거나 다시 복원할 수 없습니다.
- 컨테이너 생성(#67)은 `guest.max-per-team`개까지만 허용해야 합니다. Proxmox에 만들기 전에 기록을 먼저 저장하고 `countByTeam`으로 다시 세야, 동시에 온 요청이 상한을 넘지 않습니다.
- 복원은 항상 새 VMID로 합니다. 원본을 덮어쓰지 않습니다. 원본과 같은 노드에서, 원본 루트 디스크와 같은 스토리지에 만들며 백업에 든 디스크 크기의 합만큼 여유가 있어야 합니다. 호스트 경로 마운트가 든 백업은 복원하지 않습니다.
- 복원한 게스트는 꺼져 있고 노드가 재부팅돼도 켜지지 않습니다(`onboot=0`). MAC은 새로 만들지만 **고정 IP는 원본과 같습니다. 켜기 전에 IP를 바꿔야 합니다.**

## VMID 재사용

Proxmox는 지운 게스트의 VMID를 다시 쓰고 백업은 남깁니다. 그래서 게스트 기록의 `createdAt`보다 새로운 백업만 보여 주고 복원합니다. 게스트 기록을 만드는 쪽은 Proxmox에 생성을 요청하기 전의 시각을 `createdAt`에 넣어야 하고, 서버와 Proxmox의 시계가 맞아야 합니다.

작업도 마찬가지로 `createdAt`보다 5초 넘게 먼저 시작했으면 `TaskNotFound`로 답합니다.

## 복원 중인 기록

복원할 VMID는 Proxmox를 부르기 전에 기록으로 먼저 잡습니다. 이 기록에는 `restore` 표시가 붙고, 표시가 있는 동안에는 디스크·백업·복원을 모두 막습니다. 게스트를 조회하거나 복원 작업 상태를 물을 때 작업 결과를 확인해 표시를 정리합니다.

| 복원 결과 | 기록 | 답 |
|---|---|---|
| Proxmox가 거절 | 지움 | `ProxmoxRejected` |
| 진행 중 | 표시 유지 | `RestoreInProgress` |
| 성공 | 표시 제거 | 정상 사용 |
| 실패, 게스트 없음 | 지움 | 작업 조회는 `FAILED`, 이후 `GuestNotFound` |
| 실패, 같은 VMID에 게스트 있음 | 표시 유지 | `RestoreUnconfirmed` |
| 시작했는지 모름 | 작업 ID 없이 표시 유지 | 처음은 `OutcomeUnknown`, 이후 `RestoreUnconfirmed` |

응답만 잃은 경우에는 같은 토큰으로 새로 생긴 복원 작업을 찾아 이어 갑니다. `RestoreUnconfirmed`는 자동으로 풀리지 않고 그 팀의 새 복원도 막습니다. 운영자가 오류 로그의 VMID를 Proxmox에서 확인한 뒤, 복원된 게스트면 `restore`를 비우고 아니면 기록을 지워야 합니다. 컨테이너 삭제(#72)는 `restore`가 있는 기록을 "Proxmox에 없음"으로 보고 지우면 안 됩니다. 복원이 아직 게스트를 만드는 중일 수 있습니다.

## 필요한 토큰 권한

디스크 권한에 더해 `VM.Backup`, `VM.Allocate`, `VM.Config.Options`(`/vms/{vmid}`), 백업·대상 스토리지의 `Datastore.AllocateSpace`, 네트워크 브리지 사용 권한이 필요합니다. unprivileged가 아닌 컨테이너를 복원하려면 `/`에 `Sys.Modify`도 있어야 합니다.

## 근거

Proxmox 공식 소스를 읽고 정했습니다. 설치된 PVE에서 실행해 확인한 결과는 아닙니다.

- [vzdump·extractconfig API](https://github.com/proxmox/pve-manager/blob/ca3bcb0f76d464d365294baa4e571388a6f21912/PVE/API2/VZDump.pm), [nextid](https://github.com/proxmox/pve-manager/blob/ca3bcb0f76d464d365294baa4e571388a6f21912/PVE/API2/Cluster.pm), [작업 상태](https://github.com/proxmox/pve-manager/blob/ca3bcb0f76d464d365294baa4e571388a6f21912/PVE/API2/Tasks.pm)
- [LXC 생성·복원](https://github.com/proxmox/pve-container/blob/045dd6d6a753f58cd5467d2be84f5d72325fdb78/src/PVE/API2/LXC.pm)과 [복원 시 설정 병합](https://github.com/proxmox/pve-container/blob/045dd6d6a753f58cd5467d2be84f5d72325fdb78/src/PVE/LXC/Create.pm)
- [QEMU 생성·복원](https://github.com/proxmox/qemu-server/blob/f3896e47bef4c01587ecd38656f1ef22d4d40e3e/src/PVE/API2/Qemu.pm)
