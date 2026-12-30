package kr.baraplt.material.data.repo

import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.ProductEntity

/**
 * 수정 화면을 열어 둔 사이 서버와 맞추면, 화면에는 예전 값이 남아 있다.
 * 화면에서 손댄 칸만 바꾸고 나머지는 지금 저장된 값(now)을 지킨다. opened는 화면을 열었을 때의 값이다.
 */
object EditMerge {
    fun material(opened: MaterialEntity, form: MaterialEntity, now: MaterialEntity): MaterialEntity = now.copy(
        codeNo = pick(opened.codeNo, form.codeNo, now.codeNo),
        name = pick(opened.name, form.name, now.name),
        unit = pick(opened.unit, form.unit, now.unit),
        packUnit = pick(opened.packUnit, form.packUnit, now.packUnit),
        unitPrice = pick(opened.unitPrice, form.unitPrice, now.unitPrice),
        safetyStock = pick(opened.safetyStock, form.safetyStock, now.safetyStock),
        leadTimeDays = pick(opened.leadTimeDays, form.leadTimeDays, now.leadTimeDays),
        barcode = pick(opened.barcode, form.barcode, now.barcode)
    )

    fun product(opened: ProductEntity, form: ProductEntity, now: ProductEntity): ProductEntity = now.copy(
        codeNo = pick(opened.codeNo, form.codeNo, now.codeNo),
        name = pick(opened.name, form.name, now.name),
        sellPrice = pick(opened.sellPrice, form.sellPrice, now.sellPrice),
        barcode = pick(opened.barcode, form.barcode, now.barcode),
        safetyStock = pick(opened.safetyStock, form.safetyStock, now.safetyStock)
    )

    fun finished(opened: FinishedGoodEntity, form: FinishedGoodEntity, now: FinishedGoodEntity): FinishedGoodEntity = now.copy(
        codeNo = pick(opened.codeNo, form.codeNo, now.codeNo),
        name = pick(opened.name, form.name, now.name),
        sellPrice = pick(opened.sellPrice, form.sellPrice, now.sellPrice),
        barcode = pick(opened.barcode, form.barcode, now.barcode)
    )

    private fun <T> pick(opened: T, form: T, now: T): T = if (form == opened) now else form
}
