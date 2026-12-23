package examples.adapter.persistence

import examples.adapter.directory.Target as AdapterDirectoryTarget
import examples.adapter.excel.Target as AdapterExcelTarget
import examples.adapter.web.Target as AdapterWebTarget
import examples.application.Target as ApplicationTarget
import examples.domain.Target as DomainTarget
import examples.main.Target as MainTarget
import examples.ports.Target as PortsTarget

class UsesAllPackages(
    val domainTarget: DomainTarget,
    val portsTarget: PortsTarget,
    val applicationTarget: ApplicationTarget,
    val adapterDirectoryTarget: AdapterDirectoryTarget,
    val adapterExcelTarget: AdapterExcelTarget,
    val adapterWebTarget: AdapterWebTarget,
    val mainTarget: MainTarget,
)
