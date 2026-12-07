package org.dromara.databus.service;

import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.enums.FileDirectionEnum;
import org.dromara.databus.enums.FileSourceEnum;
import org.springframework.web.multipart.MultipartFile;

/**
 * 链路运行文件服务：台账、对象存储、去重、生命周期与执行绑定。
 * <p>
 * 文件是链路一等入参/出参，但上下文只放 {@code {"$file":"<id>"}} 描述符，
 * 字节读写统一经过本服务，不在请求 JSON、执行记录或模型上下文里传 base64。
 *
 * @author databus
 */
public interface IDatabusFileService {

    /**
     * 上传文件并登记台账。
     * <p>
     * 同用户、同内容（sha256 + 大小）命中时复用原 fileId 并顺延回收时间，不重复落存储。
     *
     * @param file   上传文件
     * @param source 来源，页面传 {@link FileSourceEnum#UPLOAD}
     * @return 文件信息（含可直填上下文的 descriptor）
     */
    DatabusFileVo upload(MultipartFile file, FileSourceEnum source);

    /**
     * 直接登记一段字节内容（执行期组件产物、下载文件转存等非表单场景）。
     * <p>
     * 与 {@link #upload} 共用去重、TTL 与归属规则；调用方负责后续绑定执行。
     *
     * @param bytes    文件字节
     * @param fileName 原始文件名
     * @param mimeType MIME 类型
     * @param source   来源，执行产物传 {@link FileSourceEnum#EXECUTION}
     * @return 文件信息（含可直填上下文的 descriptor）
     */
    DatabusFileVo store(byte[] bytes, String fileName, String mimeType, FileSourceEnum source);

    /**
     * 登记已存在对象存储的文件（不复制字节）。
     * <p>
     * 供会话附件等已有 {@code storageKey} 的场景转成运行文件：只落台账行，
     * 与 {@link #store} 共用去重、TTL 与大小限制。
     *
     * @param storageKey 对象存储 key
     * @param fileName   原始文件名
     * @param mimeType   MIME 类型
     * @param fileSize   字节数
     * @param sha256     内容指纹
     * @param source     来源，AI 助手投喂传 {@link FileSourceEnum#AGENT}
     * @return 文件信息（含可直填上下文的 descriptor）
     */
    DatabusFileVo register(String storageKey, String fileName, String mimeType, long fileSize, String sha256,
                           FileSourceEnum source);

    /**
     * 查询文件详情（校验归属）。
     *
     * @param id 文件 id
     * @return 文件信息
     */
    DatabusFileVo get(Long id);

    /**
     * 读取文件元数据（不校验归属，供执行期解析描述符使用）。
     *
     * @param id 文件 id
     * @return 台账行
     */
    DatabusFile meta(Long id);

    /**
     * 校验文件可被本次执行绑定：存在、可用、归属当前用户（无登录态放行）。
     *
     * @param id 文件 id
     * @return 台账行
     */
    DatabusFile requireBindable(Long id);

    /**
     * 读取文件字节（校验归属）。
     *
     * @param id 文件 id
     * @return 文件内容
     */
    FileContent content(Long id);

    /**
     * 认领无主文件：AI 工具线程没有登录态，台账 create_by 落成系统占位 -1，
     * 产物归到任务发起人后才能被同用户引用与下载。
     *
     * @param id     文件 id
     * @param userId 发起人用户 id
     */
    void claimOwner(Long id, Long userId);

    /**
     * 撤回文件：逻辑删除，无存活共用对象时立即删对象存储，剩余行由清理任务回收。
     *
     * @param id 文件 id
     */
    void delete(Long id);

    /**
     * 把文件绑定到一次执行：写引用、顺延回收时间。
     * <p>
     * 绑定是文件从「临时上传」转为「执行资产」的唯一入口，也是生命周期判定依据。
     *
     * @param executionId 执行记录 id
     * @param fileId      文件 id
     * @param direction   INPUT / OUTPUT
     * @param path        上下文路径，可为空
     */
    void bindToExecution(Long executionId, Long fileId, FileDirectionEnum direction, String path);

    /**
     * 清理过期文件与残留引用。
     *
     * @return 处理条数
     */
    int cleanup();

    /**
     * 文件内容载体。
     *
     * @param fileName 原始文件名
     * @param mimeType MIME 类型
     * @param bytes    字节
     */
    record FileContent(String fileName, String mimeType, byte[] bytes) {
    }

}