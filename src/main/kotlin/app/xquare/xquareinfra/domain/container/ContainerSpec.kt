package app.xquare.xquareinfra.domain.container

data class ContainerSpec(
    val os: ContainerOs,
    val cpu: ContainerCpu,
    val memory: ContainerMemory,
    val swap: ContainerSwap,
    val storage: ContainerStorage,
)
