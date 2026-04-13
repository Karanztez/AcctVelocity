package acct.manager

import com.google.gson.annotations.SerializedName

/**
  * คลาสสำหรับเก็บข้อมูล Response จาก mcprofile.io
 * (Public - เพื่อให้ไฟล์อื่นสามารถเข้าถึงได้)
 */

// สำหรับ Endpoint: /v1/bedrock/xuid/{xuid}
data class McProfileBedrockResponse(val skin: String?)

// สำหรับ Endpoint: /v1/java/uuid/{uuid}
data class McProfileJavaResponse(val textures: McProfileJavaTextures?)
data class McProfileJavaTextures(@SerializedName("head_url") val headUrl: String?)