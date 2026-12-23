package examples.ports

import examples.adapter.directory.Target as AdapterDirectoryTarget
import examples.adapter.excel.Target as AdapterExcelTarget
import examples.adapter.persistence.Target as AdapterPersistenceTarget
import examples.adapter.web.Target as AdapterWebTarget
import examples.application.Target as ApplicationTarget
import examples.domain.Target as DomainTarget
import examples.main.Target as MainTarget

class UsesAllPackages(
    val domainTarget: DomainTarget,
    val applicationTarget: ApplicationTarget,
    val adapterPersistenceTarget: AdapterPersistenceTarget,
    val adapterDirectoryTarget: AdapterDirectoryTarget,
    val adapterExcelTarget: AdapterExcelTarget,
    val adapterWebTarget: AdapterWebTarget,
    val mainTarget: MainTarget,
)
