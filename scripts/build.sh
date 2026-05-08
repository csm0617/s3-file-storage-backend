#!/bin/bash

# 文件存储服务多架构 Docker 镜像打包脚本
# 用法:
#   ./scripts/build.sh              # 构建 ARM64 + AMD64 双架构镜像
#   ./scripts/build.sh arm64        # 仅构建 ARM64 镜像
#   ./scripts/build.sh amd64        # 仅构建 AMD64 镜像

set -e

IMAGE_NAME="file-storage-service"
IMAGE_TAG="1.0.0"
PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

echo "========================================="
echo " 文件存储服务 Docker 镜像构建"
echo " 项目目录: ${PROJECT_DIR}"
echo " 镜像名称: ${IMAGE_NAME}:${IMAGE_TAG}"
echo "========================================="

# Maven 打包
echo ""
echo "[1/4] Maven 打包..."
cd "${PROJECT_DIR}"
mvn clean package -DskipTests -q
echo "Maven 打包完成"

# 构建指定架构的镜像
build_image() {
    local arch=$1
    local dockerfile="Dockerfile.${arch}"

    if [ ! -f "${PROJECT_DIR}/${dockerfile}" ]; then
        echo "错误: ${dockerfile} 不存在"
        exit 1
    fi

    echo ""
    echo "[2/4] 构建 ${arch} 镜像..."
    docker build -f "${PROJECT_DIR}/${dockerfile}" \
        -t "${IMAGE_NAME}:${IMAGE_TAG}-${arch}" \
        "${PROJECT_DIR}"
    echo "${arch} 镜像构建完成: ${IMAGE_NAME}:${IMAGE_TAG}-${arch}"
}

# 推送镜像（可选）
push_image() {
    local arch=$1
    echo ""
    echo "[3/4] 推送 ${arch} 镜像..."
    docker push "${IMAGE_NAME}:${IMAGE_TAG}-${arch}" 2>/dev/null || \
        echo "推送失败或未配置仓库，跳过推送"
}

# 导出镜像为 tar.gz
save_image() {
    local arch=$1
    local output_dir="${PROJECT_DIR}/dist"
    mkdir -p "${output_dir}"
    local output_file="${output_dir}/${IMAGE_NAME}-${IMAGE_TAG}-${arch}.tar.gz"

    echo ""
    echo "[4/4] 导出 ${arch} 镜像为 tar.gz..."
    docker save "${IMAGE_NAME}:${IMAGE_TAG}-${arch}" | gzip > "${output_file}"
    echo "${arch} 镜像已导出: ${output_file}"
    echo "文件大小: $(du -h "${output_file}" | cut -f1)"
}

# 主流程
ARCH="${1:-all}"

if [ "${ARCH}" = "arm64" ] || [ "${ARCH}" = "all" ]; then
    build_image "arm64"
    push_image "arm64"
    save_image "arm64"
fi

if [ "${ARCH}" = "amd64" ] || [ "${ARCH}" = "all" ]; then
    build_image "amd64"
    push_image "amd64"
    save_image "amd64"
fi

echo ""
echo "========================================="
echo " 构建完成"
echo "========================================="
if [ "${ARCH}" = "all" ]; then
    echo " ARM64:  ${IMAGE_NAME}:${IMAGE_TAG}-arm64"
    echo " AMD64:  ${IMAGE_NAME}:${IMAGE_TAG}-amd64"
else
    echo " ${ARCH^^}: ${IMAGE_NAME}:${IMAGE_TAG}-${ARCH}"
fi
echo ""
echo " 导出文件位于: ${PROJECT_DIR}/dist/"
echo "========================================="
