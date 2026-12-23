package examples.adapter.web

import examples.adapter.directory.Target as AdapterDirectoryTarget
import examples.adapter.excel.Target as AdapterExcelTarget
import examples.adapter.persistence.Target as AdapterPersistenceTarget
import examples.application.Target as ApplicationTarget
import examples.domain.Target as DomainTarget
import examples.main.Target as MainTarget
import examples.ports.Target as PortsTarget

class UsesAllPackages(
    val domainTarget: DomainTarget,
    val portsTarget: PortsTarget,
    val applicationTarget: ApplicationTarget,
    val adapterPersistenceTarget: AdapterPersistenceTarget,
    val adapterDirectoryTarget: AdapterDirectoryTarget,
    val adapterExcelTarget: AdapterExcelTarget,
    val mainTarget: MainTarget,
)
